# 07 Transaction integrity

**Package:** `com.fintech.integrity` · **Run:** `mvn -q test -pl 07-transaction-integrity` · PostgreSQL: `mvn test -pl 07-transaction-integrity -Ptestcontainers` (every scenario again, via `Postgres*Test`)

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

| Concern | Code | Test |
|---|---|---|
| Double-entry, atomic debit+credit | `p03_ledger/LedgerService`, `JournalEntry.balanced()`, `LedgerAccount.apply` | `DoubleEntryLedgerTest` |
| Immutable ledger | `@Immutable` + `updatable=false` on `JournalEntry`/`Posting`, unique idempotency key | `DoubleEntryLedgerTest` |
| Idempotency keys | `p05_idempotency/IdempotencyService` (reserve -> execute+complete -> release on failure) | `IdempotencyTest` incl. 12 concurrent duplicates and failure injection |
| Audit trail | `p02_audit/AuditService` hash chain, MANDATORY propagation | `AuditTrailAndReconciliationTest` (tamper detection) |
| Reconciliation | `p04_reconciliation/ReconciliationService` (journal balance, account vs postings, trial balance) | `AuditTrailAndReconciliationTest` (drift injection) |
| 2PC vs saga | `p07_twopc/TwoPhaseCoordinator`, `SagaOrchestrator` | `TwoPcVsSagaTest` (coordinator crash leaves locks; saga compensates in reverse) |
| Exactly-once effects | `p06_effects/EffectProcessor` (processed-message table in the same tx) | `ExactlyOnceEffectsTest` |

## Double-entry in 60 seconds

- Every event is a **journal** with postings that sum to zero (debits = credits). Money is never created or destroyed, only moved.
- Accounts have a **normal side**: assets/expenses are debit-normal, liabilities/equity/revenue are credit-normal. A customer wallet is a *liability* (you owe them). Deposit: `DEBIT cash / CREDIT wallet`. Transfer A->B with fee: `DEBIT wallet:A 50 / CREDIT wallet:B 49.50 / CREDIT revenue:fees 0.50`.
- The **postings table is the truth**; `balance` is a cache. Reconcile them (and the trial balance) continuously.
- Corrections are **reversing journals**, never updates.

## Idempotency protocol

```
POST /transfers  Idempotency-Key: K
1. INSERT idempotency_keys(K, hash(request), IN_PROGRESS, owner=T, reserved_at=now)   -- own tx (REQUIRES_NEW)
   unique violation -> SELECT: other hash             -> 422
                               COMPLETED              -> return stored response
                               IN_PROGRESS, fresh     -> 409 retry later
                               IN_PROGRESS, stale     -> CAS take-over (owner=T) and continue
2. BEGIN; business effect;
   UPDATE key SET COMPLETED, response WHERE owner=T AND status=IN_PROGRESS   -- 0 rows => lost it => rollback
   COMMIT                                                                    -- one tx
3. on exception: DELETE key WHERE owner=T AND status=IN_PROGRESS (own tx), rethrow
```
Why the hash: a client reusing a key with a different payload is a bug you want to surface, not silently serve a stale response.

Why the owner token (`V3__idempotency_reservation_owner.sql`):
- **Crash after reserve:** a stale reservation (older than `fintech.idempotency.in-progress-timeout`, default 30 s) is taken over instead of returning 409 forever.
- **Slow attempt overtaken:** its completion is fenced, so its late effect rolls back.
- **In-doubt commit:** the release deletes only a row that is still IN_PROGRESS for this owner, so a commit that really landed is replayed, not repeated.

## Audit chain concurrency

Appending to the chain is a read-modify-write on "the last hash". `AuditService.record` locks a single `audit_chain_head` row (`SELECT ... FOR UPDATE`) inside the business transaction, and `audit_events.prev_hash` is unique (`V2__audit_chain_head.sql`), so a fork is impossible even for writers that bypass the service. Before this fix, 16 concurrent postings produced a chain that `verifyChain()` reported as tampered (`failureInjection_concurrentPostingsNeverForkTheChain`).

## 2PC vs saga

| | 2PC (XA) | Saga |
|---|---|---|
| Atomicity | Yes (all or nothing) | No; compensations, eventually consistent |
| Isolation | Locks held across prepare/commit | None; intermediate states visible |
| Availability | Blocking if coordinator dies after prepare (in-doubt, locks held) | Each step commits locally; keeps running |
| Fit | Same datacentre, few resources, short tx (e.g. DB + JMS broker) | Cross-service, long-running, internet-facing |
| Needs | XA drivers, transaction manager (Atomikos/Narayana) | Idempotent steps and compensations, durable state (module 10) |

Modern practice: avoid distributed transactions; make each service own its data, use the outbox + idempotent consumers (module 10), and reserve 2PC for legacy integration.

## Exactly-once

Brokers give at-least-once (or Kafka's transactional exactly-once *within Kafka*). End-to-end you get **effectively-once** by making the effect idempotent: store the message id with the effect in one transaction. Kafka-specific version in module 09; outbox/inbox in module 10.

## Interview Q&A

**Q: Why not just a `balance` column?** You lose the audit trail, cannot explain a balance, cannot reconcile against statements, and concurrent updates become lost-update bugs instead of append conflicts.

**Q: How do you handle an in-doubt commit (connection dropped during COMMIT)?** Treat it as unknown; retry with the same idempotency key; the key table tells you whether the first attempt landed.

**Q: Hash-chained audit vs WORM storage?** The chain detects tampering; WORM/append-only storage (S3 Object Lock, QLDB-style journals) prevents it. Use both for regulated data; anchor chain heads externally.

**Q: Why lock a chain-head row instead of the last audit row?** The last row changes with every append, so writers would race to lock different rows; a fixed head row gives one queue, and it is released at commit or rollback together with the business write.

**Q: What if the audit write fails?** It is MANDATORY-propagated into the business transaction, so the business write rolls back too: no unaudited money movement.

**Q: Where does reconciliation run?** Continuous (streaming checks on new journals) plus daily full trial balance; discrepancies create incidents, never auto-fixes.

**Q: Why did `repository.save(new IdempotencyRecord(key))` not throw on a duplicate?** Spring Data's `save` calls `persist` only when `isNew()` is true (null id, or null `@Version`, or `Persistable.isNew()`). With an *assigned* String id it calls `merge`, which quietly turns the second insert into an UPDATE. Use `EntityManager.persist`, implement `Persistable`, or add a `@Version`. Also note that an exception from a direct `em.flush()` is Hibernate's `ConstraintViolationException`, not Spring's `DataIntegrityViolationException` (translation happens at `@Repository` proxies), hence `DuplicateKeys.isDuplicateKey`.

**Q: Why must the duplicate-key catch live outside the `@Transactional` method?** An exception thrown through any transactional proxy marks the shared transaction rollback-only; catching it and continuing ends in `UnexpectedRollbackException` at commit. Let the loser's transaction roll back, then translate the exception in a non-transactional caller.
