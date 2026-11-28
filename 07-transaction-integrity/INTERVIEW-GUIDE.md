# 07 Transaction Integrity: Interview Guide

> Double-entry bookkeeping, atomic multi-leg journals, idempotency keys, hash-chained audit trails, reconciliation, 2PC vs sagas, and exactly-once *effects*.
> Code: `com.fintech.integrity` · Run: `mvn -q test -pl 07-transaction-integrity`

---

## 1. The 60-second pitch

Money must never be created, destroyed, duplicated or moved without a trace. Four mechanisms enforce that:

| Mechanism | What it guarantees |
|---|---|
| Double-entry journals | Every movement balances to zero and is applied atomically. |
| Idempotency keys | Retries never move money twice. |
| A hash-chained audit trail | Joins the business transaction, so there is no unaudited movement, and makes tampering detectable. |
| Reconciliation | Proves that the cached balances, the postings and the trial balance agree. |

Across services there is no ACID transaction. You pick **2PC** (rarely) or a **saga** (usually), and you get **effectively-once** by storing "message processed" in the same transaction as the effect.

---

## 2. Core concepts in depth

### 2.1 Double-entry bookkeeping

| Account type | Normal side | Example |
|---|---|---|
| Asset | Debit | Cash at bank, receivables |
| Liability | Credit | **Customer wallets** (we owe customers their money) |
| Equity | Credit | Capital |
| Revenue | Credit | Fee income |
| Expense | Debit | PSP costs |

**Journal examples:**

```
Deposit 100 into wallet A        DEBIT  asset:cash        100.00
                                 CREDIT liability:wallet:A 100.00
Transfer A→B 50 with 0.50 fee    DEBIT  liability:wallet:A  50.00
                                 CREDIT liability:wallet:B  49.50
                                 CREDIT revenue:fees         0.50
```

**Invariant:** Σ debits = Σ credits for each journal, enforced by `JournalEntry.balanced()` **before** any write (`unbalancedJournalIsRejectedBeforeAnyWrite`).

**Atomicity:** all postings, plus the account balance updates, happen in one transaction. If the debit leg fails with insufficient funds, the credit legs roll back too (`overdraftRollsBackTheWholeJournalIncludingTheCreditSide`).

**The truth is the postings table.** `LedgerAccount.balance` is a cache, reconciled continuously.

**Corrections** are reversing journals. You never UPDATE or DELETE. `JournalEntry` and `Posting` are `@Immutable` with `updatable=false`.

### 2.2 Idempotency protocol (`IdempotencyService`, Stripe-style)

```
execute(key, request, operation):
  hash = sha256(json(request))
  1. RESERVE   INSERT idempotency_record(key, hash, IN_PROGRESS, owner=T, reserved_at=now)  -- own tx (REQUIRES_NEW)
               duplicate key → load existing:
                   hash differs          → PayloadMismatchException  (HTTP 422)
                   IN_PROGRESS, fresh    → InProgressException       (HTTP 409, Retry-After)
                   IN_PROGRESS, stale    → compare-and-set take-over (owner=T), continue
                   status COMPLETED      → return stored response (no second effect)
  2. EXECUTE   BEGIN; result = operation();
               UPDATE record SET COMPLETED WHERE owner=T AND status=IN_PROGRESS  -- 0 rows ⇒ ReservationLost ⇒ rollback
               COMMIT                                                            -- same tx = atomic
  3. RELEASE   on exception: DELETE record WHERE owner=T AND status=IN_PROGRESS (own tx), rethrow
```

| Test | Shows |
|---|---|
| `replayWithSameKeyReturnsStoredResponseWithoutSecondEffect` | A replay returns the stored response and moves no money |
| `sameKeyDifferentPayloadIsRejected` | The hash check |
| `concurrentDuplicatesProduceExactlyOneEffect` | **12 threads** with the same key: exactly one transfer |
| `failureInjection_operationFailureReleasesTheKeySoRetryCanSucceed` | The release path |
| `failureInjection_crashAfterReserveDoesNotBlockTheKeyForever` | A stale reservation is taken over, not 409 forever |
| `freshInProgressReservationIsStillRejectedWith409` | A live reservation is still respected |
| `failureInjection_slowAttemptThatLostItsReservationRollsBackItsEffect` | Fenced completion: the overtaken attempt's effect rolls back, money moves once |
| `failureInjection_inDoubtCommitKeepsTheKeySoTheRetryReplaysInsteadOfRepeating` | Commit landed but the caller saw an error: the key survives, and the retry replays |

**Two Spring/JPA traps hit while building this:**

1. **`repo.save()` with an assigned String id calls `merge`, not `persist`.** A duplicate insert silently becomes a SELECT + UPDATE. Use `em.persist`, implement `Persistable`, or add `@Version`.
2. **A direct `em.flush()` throws Hibernate's `ConstraintViolationException`,** not Spring's `DataIntegrityViolationException`. Translation only happens at `@Repository` proxies. `DuplicateKeys.isDuplicateKey` walks the cause chain to detect both.
   - Also, catch duplicates **outside** the transactional method. Otherwise the shared transaction is rollback-only and the commit throws `UnexpectedRollbackException`.

### 2.3 Hash-chained audit (`AuditService`)

```
hash_n = SHA-256(prev_hash | entityType | entityId | action | actor | payload | createdAt)
```

- **Propagation `MANDATORY`.** Audit can only be written inside a business transaction, and it commits or rolls back with it. There is no unaudited movement and no audit row for a movement that never happened.
- **`verifyChain()`** recomputes every link and returns the id of the first broken row (`auditChainVerifiesAndDetectsTampering` edits a payload with raw SQL).
- **Concurrency (a bug found and fixed here).** Appending is a read-modify-write on the last hash. The first version read it without a lock, so concurrent postings linked to the same predecessor and `verifyChain()` flagged tampering that never happened. Now `record()` locks a single `audit_chain_head` row (`SELECT ... FOR UPDATE`) in the business transaction, and a unique constraint on `prev_hash` makes a fork impossible even for writers that bypass the service (`failureInjection_concurrentPostingsNeverForkTheChain`, `failureInjection_databaseRejectsAForkedRowWrittenBehindTheServicesBack`).
- **Hot spot.** That lock serialises every writer. At scale, chain per entity or shard, or batch into Merkle trees and anchor the root externally (a public timestamping service, or a separate account).
- **Tamper evidence vs prevention.** The chain *detects* tampering. WORM storage (S3 Object Lock), restricted grants and separation of duties *prevent* it.

### 2.4 Reconciliation (`ReconciliationService`)

Three checks:

1. **Every journal balances:** Σ debits = Σ credits.
2. **Account vs postings:** `account.balance` = Σ postings for that account, signed by its normal side.
3. **Trial balance:** across all accounts, Σ debit-normal balances = Σ credit-normal balances.

`reconciliationIsCleanAfterNormalPostingsAndFlagsInjectedDrift` corrupts a balance with raw SQL and expects a finding. **In production**, also reconcile *externally*: the ledger against bank statements (camt.053, MT940) and PSP settlement files. Breaks open cases. They are never auto-corrected.

### 2.5 2PC vs saga (`p07_twopc/`)

| | 2PC (`TwoPhaseCoordinator`) | Saga (`SagaOrchestrator`) |
|---|---|---|
| Protocol | Prepare (vote) → commit / abort | Sequence of local transactions, each with a compensation |
| Atomicity | Yes | No. Eventually consistent through compensation. |
| Isolation | Locks held from prepare to commit | None. Intermediate states are visible. |
| Failure mode | **Coordinator crash after prepare means participants are in doubt, holding locks** (`failureInjection_coordinatorCrashAfterPrepareLeavesParticipantsBlockedHoldingLocks`) | A step fails, so completed steps are compensated **in reverse order** (`sagaCompensatesCompletedStepsInReverseOrderOnFailure`) |
| Availability | Blocking | Non-blocking |
| Fit | One data centre, XA-capable resources, short transactions | Microservices, long-running work, third parties |

**Saga design rules:**
- Compensations must be idempotent and commutative where possible.
- Compensations are semantic: a "refund", not a "delete".
- Some steps cannot be compensated (an email was sent). Put them last, as *pivot* or *retriable* steps.
- Persist saga state durably (module 10).
- Saga isolation counter-measures: semantic locks (a `PENDING` status), commutative updates, re-reading values, and ordering steps by risk.

### 2.6 Exactly-once effects (`p06_effects/`)

Brokers deliver **at least once**. The consumer makes the *effect* idempotent:

```
EffectProcessor (non-transactional caller)
  try { EffectApplier.apply(msg) }            // @Transactional: INSERT processed_message(msg.id) + apply effect
  catch (duplicate key) { /* already applied: ack and move on */ }
```

| Test | Shows |
|---|---|
| `redeliveredMessageIsAppliedOnce` | A redelivered message has one effect |
| `concurrentRedeliveriesStillApplyOnce` | Concurrent redeliveries still have one effect |
| `failureInjection_crashAfterEffectBeforeAckIsSafeBecauseEffectAndDedupCommitTogether` | The consumer applied and committed, then crashed before acking. The broker redelivers, and the dedup row blocks a second effect. |

---

## 3. Code map

| Package | Classes | Tests |
|---|---|---|
| `p01_support` | `DuplicateKeys` | used by `p05_idempotency` and `p06_effects` |
| `p02_audit` | `AuditService`, `AuditEvent` | `AuditTrailAndReconciliationTest` |
| `p03_ledger` | `JournalEntry`, `Posting`, `LedgerAccount`, `AccountType`, `Direction`, `PostingCommand`, `LedgerService` | `DoubleEntryLedgerTest` |
| `p04_reconciliation` | `ReconciliationService` | `AuditTrailAndReconciliationTest` |
| `p05_idempotency` | `IdempotencyService`, `IdempotencyRecord`, `TransferFacade`, `IdempotencyExceptions` | `IdempotencyTest` |
| `p06_effects` | `EffectProcessor`, `EffectApplier`, `ProcessedMessage` | `ExactlyOnceEffectsTest` |
| `p07_twopc` | `TwoPhaseCoordinator`, `Participant`, `InMemoryAccountParticipant`, `SagaOrchestrator` | `TwoPcVsSagaTest` |

---

## 4. Pitfalls

0. **Duplicates as exceptions (fixed here).** The idempotency reservation and the processed-message claim used to detect duplicates by catching the constraint violation. That is correct, but it costs a rollback and Hibernate logs **ERROR** for every legitimate client retry or redelivery. `p01_support/KeyClaims` returns a boolean instead: `INSERT ... ON CONFLICT DO NOTHING` on PostgreSQL (a concurrent uncommitted duplicate waits, then inserts nothing), and JDBC + SQLSTATE 23505 on H2, which has no ON CONFLICT.
   - **Over-broad duplicate detection (fixed here).** `DuplicateKeys` treated every SQLSTATE 23xxx as "duplicate". A NOT NULL, FK or CHECK failure on a claim would then report "already processed" and silently drop the message. Only 23505 means duplicate (`KeyClaimsTest`).
   - **Unbounded verification (fixed here).** `verifyChain` loaded the whole audit table into one persistence context. It now pages by keyset and clears the context, so memory is O(batch) (`AuditChainBatchingTest` forces a page size of 3).
1. **A single `balance` column with no ledger.** Balances cannot be explained, reconciled or audited.
2. **Idempotency key without a request hash.** Wrong responses are served silently.
3. **Idempotency record in a different transaction from the effect.** A crash between them gives a double effect, or a lost one.
4. **Never releasing keys after failure,** or reservations with no timeout. A crash after reserve leaves the client with 409 forever.
   - **Releasing unconditionally.** If the commit landed but the caller saw an error, deleting the key lets the retry move money twice. Delete only rows still IN_PROGRESS for your owner token.
5. **Never expiring keys.** The table grows forever. Use a TTL of about 24 h, and keep the key on the business row longer if needed.
6. **Compensations that are not idempotent.** A retried refund refunds twice.
7. **"Exactly-once delivery" claims.** Only effects can be exactly-once.

---

## 5. Interview Q&A

### Fundamentals

**Q1. What is double-entry bookkeeping, and why do fintechs use it?**
Every transaction records equal debits and credits across at least two accounts, so the books always balance. It makes errors detectable (the trial balance), makes every balance explainable, and matches how regulators and auditors think.

**Q2. Is a customer wallet a debit or a credit account?**
From the company's point of view it is a **liability**: we owe the customer, so it is credit-normal. Customer deposits *credit* the wallet and *debit* cash.

**Q3. What is an idempotency key?**
A client-generated unique id sent with a mutating request. The server stores the key with the request hash and the response. Retries with the same key return the original response without repeating the side effect.

**Q4. 2PC in one sentence, and its main weakness?**
A coordinator asks all participants to *prepare* (durably vote yes), then tells them to commit. If the coordinator dies after prepare, participants are stuck in doubt, holding locks.

**Q5. What is a saga?**
A sequence of local transactions, each publishing an event or command for the next. On failure, compensating transactions undo completed steps in reverse order.

### Intermediate

**Q6. Walk through concurrent duplicate requests with the same idempotency key.**
1. Both try to INSERT the key.
2. The unique constraint lets exactly one succeed.
3. The loser reads the record. If it is `IN_PROGRESS`, it returns 409. If it is `COMPLETED`, it replays the response.

The winner runs the effect and marks the record completed in one transaction. The 12-thread test proves exactly one effect.

**Q7. Why reserve the key in a separate transaction?**
So the reservation is visible to concurrent requests immediately, giving the 409 instead of blocking. It also means a failure in the business transaction does not leave stale data: the release step deletes the record. Some designs use a single transaction and rely on the unique-index wait instead.

**Q8. How does a hash chain detect tampering?**
Each row's hash covers its content and the previous row's hash. Changing any field changes that row's hash, which no longer matches the next row's `prev_hash`. An attacker would have to rewrite every later row *and* the externally anchored head.

**Q9. Why is audit propagation `MANDATORY` rather than `REQUIRES_NEW`?**
The audit must match reality. With `REQUIRES_NEW`, a rolled-back transfer would leave an audit row claiming it happened. With `MANDATORY`, both commit or neither does. Failed *attempts* are logged separately, for example as security logs.

**Q10. What is "effectively once"?**
At-least-once delivery plus an idempotent effect. Usually that means storing the message id in a dedup (inbox) table in the same transaction as the effect, so redeliveries are detected and skipped.

**Q11. What does reconciliation check, and how often?**
Internally: journal balance, account vs postings, and the trial balance. Externally: ledger vs bank and PSP statements. Run continuous checks on new journals, plus a full daily run. Breaks raise incidents with owners and an SLA.

### Senior

**Q12. Design a ledger service for 10k transfers per second.**
- **Storage:** an append-only postings table, partitioned by time or account hash, with balances in a separate table updated in the same transaction.
- **Hot accounts:** sub-account sharding for fee and settlement accounts.
- **Correctness:** idempotency on every command, and optimistic or ordered pessimistic locking.
- **Events:** published through the outbox.
- **Assurance:** continuous reconciliation, a hash chain per partition, and snapshots for fast historical balances.
- **Performance:** batch posting for internal flows, and read models for history (CQRS, module 08).

**Q13. When would you still use 2PC?**
- Legacy integration where a DB update and a message broker (IBM MQ) must be atomic and both support XA.
- Same network, short transactions, few participants.

Even then, the outbox pattern usually replaces it.

**Q14. How do you make saga compensations safe?**
- Make each compensation idempotent, keyed by saga id and step.
- Make compensations retriable until they succeed, and alert on stuck sagas.
- Model irreversible steps as pivots placed at the end.
- Use semantic locks (`PENDING` status) to hide intermediate states from users.
- Persist the saga log, and design compensations as business operations (refund, reversal journal).

**Q15. A client gets a timeout on `POST /transfers`. What should they do, and what does the server guarantee?**
Retry with the **same** idempotency key. The server guarantees one of three outcomes:
- If the first attempt committed, the client gets the stored response.
- If it is still running, the client gets 409 and backs off.
- If it failed and released the key, the retry executes.

No double movement in any case.

**Q16. How do you handle a correction to a posted transaction?**
Post a reversing journal that references the original, then post the correct journal. Both are audited. Balances and reports stay explainable, and the history is never rewritten.

### Scenario

**Q17. The trial balance is off by 12.34 this morning. Steps?**
1. Find the unbalanced journals: Σ debit ≠ Σ credit by `journal_id`.
2. If none, find accounts whose cached balance differs from their postings.
3. Check for raw SQL changes. Audit chain verification will flag them.
4. Check deploys and migrations since the last clean run.
5. Open an incident, freeze the affected flows if needed, post a correcting journal with approval (four-eyes), and add a constraint or test to prevent a repeat.

**Q18. The consumer applied a payment, then crashed before acking Kafka. What happens?**
Kafka redelivers. The dedup insert fails on the primary key, so the processor treats the message as already applied, acks it and moves on. One effect. That is `failureInjection_crashAfterEffectBeforeAckIsSafe...`.

**Q19. The 2PC coordinator crashed after prepare. What do participants do?**
They must wait, holding locks, until the coordinator recovers and reads its log, or an operator decides heuristically (with the risk of a heuristic mixed outcome). This blocking is why internet-scale systems prefer sagas.

---

## 6. Hands-on drills

1. Add a 24 h expiry and a sweeper to `IdempotencyRecord`. Make an expired key behave like a new one.
2. Add a `reverse(journalId)` method and a reconciliation test.
3. Change audit chaining to per-entity chains and update `verifyChain`.
4. Add a 3-step saga where step 2's compensation fails once. Make the orchestrator retry it.
