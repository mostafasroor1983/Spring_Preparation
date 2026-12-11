# 06 Database Deep Dive: Misconceptions and Advanced Topics

> Pools, isolation, locking, queues and deadlocks: what people assume, why it fails, a minimal fix, and the scenario that proves it. Every scenario runs twice: `H2DbDeepDiveTest` and `PostgresDbDeepDiveTest` (PostgreSQL 16, `-Ptestcontainers`).
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "A bigger connection pool means more throughput."

**Why it fails.** The database has a fixed number of cores and disks. Past that point, extra connections add context switching, lock contention and memory (about 10 MB per PostgreSQL backend). Throughput flattens and latency rises. Pools are also per pod: 20 pods × 50 connections is 1000 backends.

```yaml
hikari.maximum-pool-size: 100        # Wrong: "for safety"
hikari:
  maximum-pool-size: 10              # Right: start near cores x 2 on the DB, measured
  connection-timeout: 1000           # and fail fast (the default is 30 s)
```

**Rule.** Size from Little's law (connections ≈ throughput × query time), cap the total across pods, and alert on `hikaricp.connections.pending`.

**Proven by:** `PostgresDbDeepDiveTest.hikariPoolExhaustionFailsFastAfterConnectionTimeout`

### M2. "My transactions are isolated, so concurrent updates are safe."

**Why it fails.** The default level in PostgreSQL is **READ COMMITTED**. Each statement sees fresh committed data, but a *read-modify-write* in application code still loses updates:

```text
T1: SELECT balance → 100        T2: SELECT balance → 100
T1: UPDATE balance = 110        T2: UPDATE balance = 110     ← T1's +10 is gone
```

```java
a.setBalance(a.getBalance().add(ten));                                   // Wrong: read-modify-write
jdbc.update("update accounts set balance = balance + ? where id = ?", ten, id);   // Right A: atomic SQL
repo.findByIdForUpdate(id)                                               // Right B: SELECT ... FOR UPDATE
@Version long version;                                                   // Right C: detect and retry
```

**Rule.** Never compute a new value from a stale read. Use atomic SQL, a row lock, or optimistic versioning.

**Proven by:** `PostgresDbDeepDiveTest.lostUpdateWithReadModifyWriteAndTwoFixes`, `PostgresDbDeepDiveTest.nonRepeatableReadHappensUnderReadCommittedButNotUnderRepeatableRead`

### M3. "Put the retry loop inside the `@Transactional` method."

**Why it fails.** After an optimistic-lock failure, deadlock or serialisation error, the transaction is **rollback-only**: every retry inside it runs in a doomed transaction, and commit throws anyway.

```java
@Transactional void transfer() { for (;;) try { doIt(); return; } catch (OptimisticLockingFailureException e) {} } // Wrong

void transferWithRetry() {                         // Right: NOT transactional
  for (int attempt = 1;; attempt++) {
    try { transfers.transferOptimistic(...); return; }          // each attempt is a fresh transaction
    catch (ConcurrencyFailureException e) { if (attempt >= max) throw e; sleepWithJitter(attempt); }
  }
}
```

**Rule.** Retry outside the transaction, with backoff and jitter, only for idempotent work.

**Proven by:** `PostgresDbDeepDiveTest.optimisticConflictsAreDetectedAndRetriedWithoutLosingMoney`

### M4. "Deadlocks are a database bug; I'll increase the timeout."

**Why it fails.** A deadlock is a **cycle in your lock order**: T1 locks A then wants B, while T2 locks B then wants A. The database correctly kills one victim. A longer timeout only makes users wait longer for the same failure.

```java
lock(from); lock(to);                     // Wrong: A→B and B→A deadlock
Account first = min(from, to), second = max(from, to);
lock(first); lock(second);                // Right: one global order (by id)
```

**Rule.** Lock rows in one global order, keep transactions short, and retry the victim (it is a `ConcurrencyFailureException`).

**Proven by:** `PostgresDbDeepDiveTest.deadlockIsDetectedAndExactlyOneTransactionLosesThenOrderedLockingAvoidsIt`

### M5. "N+1 queries are visible in tests; they would show up as slowness."

**Why it fails.** Test datasets are tiny, so 1 + 3 queries take a millisecond. In production, 1 + 50,000 queries take a minute. Timing-based tests never catch it.

```java
customers.findAll().forEach(c -> c.getAccounts().size());   // Wrong: one SELECT per customer

@EntityGraph(attributePaths = "accounts") List<Customer> findAllWithAccounts();   // Right: one query
// and assert on the statement count, not the time:
assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
```

**Rule.** Assert on the **number of statements** (Hibernate statistics, datasource-proxy) in tests that load collections.

**Proven by:** `PostgresDbDeepDiveTest.nPlusOneIsVisibleInStatisticsAndFixedByEntityGraph`

### M6. "If it works on H2, it works on PostgreSQL."

**Why it fails.** Locking semantics differ. This module found one: PostgreSQL applies `LIMIT` **after** skipping locked rows; H2 2.2 applies it **before**, so a worker could get an empty batch while free rows exist. Error codes, isolation behaviour and SQL syntax differ too (H2 has no `ON CONFLICT`, as module 07 found).

**Rule.** Run concurrency and SQL-dialect tests on the production engine (Testcontainers). Keep H2 for fast feedback only.

**Proven by:** `PostgresDbDeepDiveTest.skipLockedHandsDisjointBatchesToConcurrentWorkers`, `H2DbDeepDiveTest.skipLockedHandsDisjointBatchesToConcurrentWorkers`

### M7. "If `commit()` threw, nothing was written."

**Why it fails.** A network failure *during* commit is **in doubt**: the database may have committed before the connection dropped. Retrying blindly can apply the operation twice, while assuming failure can lose it.

**Rule.** Make the operation idempotent (a unique business key or idempotency key). On retry, the key tells you whether the first attempt landed (module 07).

**Proven by:** `PostgresDbDeepDiveTest.failureInjection_connectionUnavailableAndCommitFailureLeaveNoPartialWrites`

---

## Advanced topics made clear

### A1. The pool self-deadlock, in four lines

```
pool size 1, thread T:  @Transactional outer()            → holds connection #1
                          → @Transactional(REQUIRES_NEW) inner() → needs connection #2
                          → waits... nobody can return #1 (T is waiting) → deadlock (or timeout)
```

General form: N threads, each holding one connection and waiting for another, with a pool of N. The fix is a pool of at least concurrency × nesting depth, or no `REQUIRES_NEW` on hot paths.

**Proven by:** `PoolSelfDeadlockTest.requiresNewWithExhaustedPoolTimesOutInsteadOfHangingForever`, `PostgresDbDeepDiveTest.requiresNewBorrowsASecondConnectionWhileTheOuterOneIsSuspended`

### A2. `SKIP LOCKED` as a work queue

```sql
BEGIN;
SELECT * FROM work_items WHERE status = 'NEW' ORDER BY id LIMIT 10 FOR UPDATE SKIP LOCKED;   -- my rows only
UPDATE work_items SET status = 'CLAIMED' ...;
COMMIT;                                 -- a worker crash = rollback = the rows become claimable again
```

Workers never block each other, and nothing is lost on a crash. Move to Kafka when you need fan-out, replay or very high throughput.

### A3. Optimistic or pessimistic: a decision rule

- **Contention low** (one user edits their own data): optimistic, with a retry or a 409.
- **Contention high on a few rows** (a merchant settlement account): pessimistic `FOR UPDATE` with a lock timeout and ordered locking, or atomic SQL. For extreme hot spots, shard the row into sub-accounts.

**Proven by:** `PostgresDbDeepDiveTest.pessimisticLockMakesTheSecondWriterWait`

---

## Takeaway

1. Small pools fail fast. Size by measurement, not by fear.
2. READ COMMITTED does not stop lost updates. Use atomic SQL, `FOR UPDATE` or `@Version`.
3. Retry outside the transaction. Lock in a global order.
4. Count statements, not milliseconds. Test locking on the real engine.
5. A failed commit is *unknown*, and only idempotency resolves it.
