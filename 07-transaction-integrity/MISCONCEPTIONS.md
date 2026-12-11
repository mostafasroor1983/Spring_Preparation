# 07 Transaction Integrity: Misconceptions and Advanced Topics

> Double-entry, idempotency, audit, reconciliation, distributed transactions and exactly-once: what people assume, why it fails, a minimal fix, and the test that proves it. Every scenario also runs on PostgreSQL (`Postgres*Test`, `-Ptestcontainers`).
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "A `balance` column is the source of truth."

**Why it fails.** A single number cannot explain itself: you can't answer "why is it 49.50?", reconcile it against a bank statement, or detect a bad update. Concurrent read-modify-write also silently loses money.

```sql
UPDATE wallets SET balance = balance - 50 WHERE id = 'A';    -- Wrong: no history, no proof

-- Right: an append-only journal that balances; the balance is a cache of the postings
journal J1: DEBIT wallet:A 50.00 | CREDIT wallet:B 49.50 | CREDIT revenue:fees 0.50   (sum = 0)
```

**Rule.** Postings are the truth: every journal balances and is immutable, and the cached balance is reconciled against them.

**Proven by:** `DoubleEntryLedgerTest.depositThenTransferWithFeeKeepsEveryJournalBalanced`, `DoubleEntryLedgerTest.unbalancedJournalIsRejectedBeforeAnyWrite`, `AuditTrailAndReconciliationTest.reconciliationIsCleanAfterNormalPostingsAndFlagsInjectedDrift`

### M2. "An idempotency key is just a unique index on the request."

**Why it fails.** A unique index stops the second **insert**, but the client still needs the **first response**, and real life adds four more cases:
1. The same key with a *different* payload (a client bug): must be rejected, not answered with the old result.
2. The first request is *still running*: answer 409, not a duplicate effect.
3. The first attempt *crashed after reserving*: the key must not block retries forever.
4. The commit's outcome is *unknown*: a retry must replay, not repeat.

```text
reserve(key, hash, owner)  → insert-if-absent (ON CONFLICT DO NOTHING)
  existing & other hash    → 422      existing & COMPLETED → replay stored response
  existing & fresh IN_PROGRESS → 409  existing & stale IN_PROGRESS → CAS take-over
execute + complete WHERE owner = me  → 0 rows = I was overtaken → roll my effect back
on error: DELETE WHERE owner = me AND status = IN_PROGRESS   (never deletes a committed result)
```

**Rule.** Store the key, request hash, owner, status and response. Fence the completion, and release only what you own.

**Proven by:** `IdempotencyTest.sameKeyDifferentPayloadIsRejected`, `IdempotencyTest.freshInProgressReservationIsStillRejectedWith409`, `IdempotencyTest.failureInjection_crashAfterReserveDoesNotBlockTheKeyForever`, `IdempotencyTest.failureInjection_slowAttemptThatLostItsReservationRollsBackItsEffect`, `IdempotencyTest.failureInjection_inDoubtCommitKeepsTheKeySoTheRetryReplaysInsteadOfRepeating`

### M3. "Duplicates are errors, so catching the constraint violation is the clean way to detect them."

**Why it fails.** For idempotency keys and message ids, a duplicate is the **expected** outcome of every retry. Detecting it via an exception costs a rollback, makes Hibernate log **ERROR** for every legitimate retry (alert fatigue), and inside a `@Transactional` method leaves the transaction rollback-only. This module used to do exactly that: 30 ERROR lines per build.

```java
try { em.persist(new ProcessedMessage(id)); em.flush(); }      // Wrong: exception-driven control flow
catch (ConstraintViolationException e) { return false; }

boolean claimed = claims.insertIfAbsent("processed_messages", "message_id", row);   // Right: a return value
// PostgreSQL: INSERT ... ON CONFLICT (message_id) DO NOTHING  → 1 row = mine, 0 rows = duplicate
```

**Rule.** Expected outcomes are return values. Keep exceptions for real integrity failures.

**Proven by:** `KeyClaimsTest.firstClaimWinsAndADuplicateIsAReturnValueNotAnException`, `PostgresKeyClaimsTest.picksTheStrategyForTheDatabase`

### M4. "Any constraint violation on the claim means 'already processed'."

**Why it fails.** SQLSTATE class 23 covers several different failures:

| SQLSTATE | Violation | Duplicate? |
|---|---|---|
| 23505 | unique | **yes** |
| 23502 | NOT NULL | no |
| 23503 | foreign key | no |
| 23514 | CHECK | no |

Treating all of them as duplicates tells the broker "done" for a message that was **never applied**, which silently drops money. This module had that bug.

```java
sql.getSQLState().startsWith("23")      // Wrong: NOT NULL becomes "already processed"
"23505".equals(sql.getSQLState())       // Right: only unique_violation is a duplicate
```

**Rule.** Classify duplicates by 23505 (or Spring's `DuplicateKeyException`) only.

**Proven by:** `KeyClaimsTest.onlyUniqueViolationsCountAsDuplicates`, `KeyClaimsTest.otherIntegrityViolationsAreNeverMistakenForDuplicates`

### M5. "Kafka's exactly-once means my consumer applies each payment exactly once."

**Why it fails.** Kafka's exactly-once covers **Kafka-to-Kafka** (consume, produce, commit offsets atomically). Your database is not part of it. A consumer that writes to the database and then crashes before committing the offset gets the message again.

```text
Right: effectively-once = at-least-once delivery + idempotent effect
BEGIN; claim(message_id); apply effect; COMMIT;   -- a redelivery claims 0 rows and applies nothing
```

**Rule.** Record "processed" in the **same transaction** as the effect.

**Proven by:** `ExactlyOnceEffectsTest.failureInjection_crashAfterEffectBeforeAckIsSafeBecauseEffectAndDedupCommitTogether`, `ExactlyOnceEffectsTest.concurrentRedeliveriesStillApplyOnce`

### M6. "Appending to a hash-chained audit log is a simple insert."

**Why it fails.** Each row hashes the **previous** row's hash, so an append is a read-modify-write on "the last hash". Two concurrent postings read the same last hash and both link to it. The chain forks, and verification reports tampering that never happened. This module shipped that bug, and 16 concurrent postings reproduced it.

```java
String prev = repo.findTopByOrderByIdDesc()...;     // Wrong: two writers read the same prev

String prev = em.createNativeQuery("select last_hash from audit_chain_head where id = 1 for update")
                .getSingleResult();                 // Right: one writer at a time, released at commit
// plus: unique (prev_hash), so the DB refuses any fork even from code that bypasses the service
```

**Rule.** Serialise appends on a chain-head row, and let a unique constraint make forks impossible.

**Proven by:** `AuditTrailAndReconciliationTest.failureInjection_concurrentPostingsNeverForkTheChain`, `AuditTrailAndReconciliationTest.failureInjection_databaseRejectsAForkedRowWrittenBehindTheServicesBack`

### M7. "2PC gives me atomicity across services, so it's the safe choice."

**Why it fails.** If the coordinator dies after participants vote "prepared", they must **wait**, holding locks, until it comes back. Availability drops to that of the weakest participant, and in-doubt locks block unrelated traffic.

**Rule.** Across services, use a **saga**: local transactions plus compensations in reverse order, with every step idempotent. Keep 2PC for short transactions between XA resources in one data centre.

**Proven by:** `TwoPcVsSagaTest.failureInjection_coordinatorCrashAfterPrepareLeavesParticipantsBlockedHoldingLocks`, `TwoPcVsSagaTest.sagaCompensatesCompletedStepsInReverseOrderOnFailure`

---

## Advanced topics made clear

### A1. Why `ON CONFLICT DO NOTHING` is safe under concurrency

Two transactions insert key K at the same moment:
1. T1 inserts K. The row is uncommitted, and the unique index entry is held.
2. T2 inserts K and **waits** for T1, rather than failing immediately.
3. If T1 **commits**, T2 does nothing and reports 0 rows. If T1 **rolls back**, T2 inserts and reports 1 row.

Exactly one winner, no exception, no rollback. H2 2.2 lacks the syntax, so `KeyClaims` falls back to a JDBC insert and treats 23505 as "not mine".

### A2. Memory-safe verification of a long chain

Verifying a chain is sequential, but it does not need the whole table in memory:

```java
while (!(page = repo.findPageAfter(lastId, Limit.of(500))).isEmpty()) { check(page); lastId = last(page); em.clear(); }
```

Keyset pagination (`id > lastId`) stays fast however deep you go, unlike `OFFSET`, and `clear()` keeps the persistence context at O(batch).

**Proven by:** `AuditChainBatchingTest.chainIsVerifiedAcrossPageBoundariesAndTamperingAtABoundaryIsFound`

### A3. Reconciliation runs in three layers

1. **Every journal balances:** Σ debits = Σ credits per journal.
2. **Every cached balance equals its postings,** signed by the account's normal side.
3. **The trial balance is zero:** across all postings, debits − credits = 0.

All three are SQL aggregations, streamed row by row. A break opens an incident; nothing auto-corrects money.

---

## Takeaway

1. Postings are the truth, balances are a cache, and corrections are reversing entries.
2. Idempotency means storing the key, hash, owner, status and response, fencing completion and releasing only what you own.
3. Duplicates you expect are return values (`ON CONFLICT`). Only 23505 is a duplicate.
4. "Exactly-once" means an idempotent effect committed with its dedup record.
5. Serialise chain appends, and prefer sagas to 2PC across services.
