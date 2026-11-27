# 06 Database Deep Dive: Interview Guide

> HikariCP sizing and exhaustion, transaction propagation cost, isolation levels and anomalies, lost updates, optimistic vs pessimistic locking, `SKIP LOCKED` work queues, N+1, deadlocks, and chaos testing of the datasource.
> Code: `com.fintech.db` · Run: `mvn -q test -pl 06-db-deep-dive` (H2) · `mvn test -Ptestcontainers -pl 06-db-deep-dive` (PostgreSQL 16)

---

## 1. The 60-second pitch

Most production incidents in money systems are **database concurrency** incidents:

- lost updates
- deadlocks
- pool exhaustion
- N+1 query storms
- in-doubt commits

This module reproduces each one **deterministically in a test**. The same suite runs twice, against H2 and against real PostgreSQL in Testcontainers. Each test also shows the fix. When an interviewer asks "how would you debug X?", you can say "I reproduced X in a test, and here is the fix".

---

## 2. Core concepts in depth

### 2.1 Connection pooling (HikariCP)

```yaml
hikari:
  maximum-pool-size: 4          # tiny on purpose
  connection-timeout: 1000      # fail fast (default 30 s!)
  max-lifetime: 1800000         # < DB / proxy / LB idle timeout
  leak-detection-threshold: 20000
```

- **Why pool?** Opening a TCP connection, doing the TLS handshake and authenticating costs milliseconds and DB memory (around 10 MB per PostgreSQL backend).
- **Sizing.** Start from `connections ≈ (cores × 2) + effective_spindles` *on the DB side*. That total is shared by **all** application instances. With 20 pods × 10 connections, that is 200 backends.
- **Exhaustion.** Threads wait up to `connection-timeout`, then get `SQLTransientConnectionException`. Fast failure is better than threads piling up until the HTTP layer times out (`hikariPoolExhaustionFailsFastAfterConnectionTimeout`).
- **Metrics:** `hikaricp.connections.active`, `.pending`, `.acquire` (a timer), and `.usage`. Alert when `pending > 0` lasts more than N seconds.

### 2.2 Propagation costs connections

`REQUIRES_NEW` suspends the outer transaction, which **keeps its connection**, and borrows a second one (`requiresNewBorrowsASecondConnectionWhileTheOuterOneIsSuspended`).

**Self-deadlock:** if the pool size is P and P threads are each inside an outer transaction and each wants a `REQUIRES_NEW` connection, every thread waits forever, or for `connection-timeout`. `PoolSelfDeadlockTest` reproduces this with a pool size of 1. **Rule:** pool ≥ concurrency × nesting depth, or avoid `REQUIRES_NEW` on hot paths.

### 2.3 Isolation levels and anomalies

| Anomaly | Example | Prevented by |
|---|---|---|
| Dirty read | Read uncommitted data that later rolls back | READ COMMITTED+ |
| Non-repeatable read | Read a row twice in one transaction and see different values | REPEATABLE READ+ |
| Phantom | Re-run a range query and new rows appear | SERIALIZABLE (PostgreSQL RR also prevents it) |
| Lost update | Two transactions both read 100, both write 100+10, so one increment is lost | `FOR UPDATE`, atomic SQL, `@Version`, PostgreSQL RR (errors) |
| Write skew | Two doctors both check "≥1 on call" and both go off call | SERIALIZABLE or explicit locks |

**PostgreSQL specifics:**
- READ COMMITTED is the default. Each *statement* sees a new snapshot.
- REPEATABLE READ takes one snapshot at the first statement. Writing a row that someone else changed since then gives `could not serialize access` (40001).
- SERIALIZABLE uses SSI. Expect 40001 errors and retry the whole transaction.

**MySQL InnoDB** defaults to REPEATABLE READ with gap and next-key locks. **Oracle** offers READ COMMITTED and SERIALIZABLE only.

**Test:** `nonRepeatableReadHappensUnderReadCommittedButNotUnderRepeatableRead`, in `IsolationDemoService`.

### 2.4 Lost update and three fixes (`lostUpdateWithReadModifyWriteAndTwoFixes`)

```
T1: SELECT balance → 100          T2: SELECT balance → 100
T1: UPDATE balance = 110          T2: UPDATE balance = 110   ← T1's +10 lost
```

1. **Pessimistic lock:** `SELECT ... FOR UPDATE` makes T2 wait for T1's commit, then read 110.
2. **Atomic SQL:** `UPDATE accounts SET balance = balance + :delta WHERE id = :id AND balance + :delta >= 0`. No read at all, and the overdraft rule is in the WHERE clause.
3. **Optimistic lock:** `@Version` makes T2 update 0 rows. T2 gets an exception and retries.

### 2.5 Optimistic plus retry (`RetryingTransferService`)

```java
for (attempt = 1;; attempt++) {
  try { transfers.transferOptimistic(from, to, amount); return; }      // @Transactional bean
  catch (ConcurrencyFailureException e) { if (attempt >= max) throw e; backoffWithJitter(attempt); }
}
```

- The retry is **outside** the transactional bean. Retrying inside a doomed transaction is pointless.
- `ConcurrencyFailureException` covers optimistic failures, deadlock losers (40P01) and serialisation failures (40001).
- Use backoff with **jitter** to avoid synchronised retry storms.
- Retry only idempotent operations. A transfer here is idempotent per attempt because the failed attempt rolled back fully.
- **Test:** `optimisticConflictsAreDetectedAndRetriedWithoutLosingMoney`. N concurrent transfers run, the total money is conserved, and retries are counted.

### 2.6 Pessimistic locking (`pessimisticLockMakesTheSecondWriterWait`)

The second writer blocks until the first commits. Always set a lock timeout, with `jakarta.persistence.lock.timeout` or `SET lock_timeout` (H2: `LOCK_TIMEOUT=3000` in the URL). Variants:

| Clause | Meaning |
|---|---|
| `FOR UPDATE` | Exclusive row lock |
| `FOR NO KEY UPDATE` | Weaker. Does not block FK checks from child inserts. PostgreSQL uses it for plain UPDATEs. |
| `FOR SHARE` | Shared lock. Others may read-lock but not write. |
| `NOWAIT` | Fail immediately if locked |
| `SKIP LOCKED` | Ignore locked rows |

### 2.7 `SKIP LOCKED` work queue (`WorkQueueService`)

```sql
SELECT * FROM work_items WHERE status = 'NEW' ORDER BY id LIMIT :n FOR UPDATE SKIP LOCKED
```

- Concurrent workers claim **disjoint** batches without blocking each other (`skipLockedHandsDisjointBatchesToConcurrentWorkers`).
- `Propagation.MANDATORY`: the caller owns the transaction, and therefore how long the claim lasts.
- **Dialect gotcha found while building:** PostgreSQL applies `LIMIT` *after* skipping locked rows. H2 2.2 applies it *before*, so it can return an empty batch while free rows exist. On H2, the service probes candidate ids one by one.
- **When to use it:** modest throughput, enqueue in the same transaction as business data (an outbox, module 10), and no extra infrastructure. **Move to Kafka** when you need fan-out, replay, retention or very high throughput.

### 2.8 N+1 (`nPlusOneIsVisibleInStatisticsAndFixedByEntityGraph`)

`findAll()` customers, then access each customer's accounts. That is 1 + N SELECTs. The test counts statements with Hibernate `Statistics` (`generate_statistics: true`), then fixes it:

- `@EntityGraph(attributePaths = "accounts")` or `JOIN FETCH`: one query.
- `hibernate.default_batch_fetch_size=50`: 1 + N/50 queries.
- DTO projections: select only the columns you need.
- Beware `JOIN FETCH` + pagination. Hibernate paginates in memory (HHH90003004). Use two queries: ids page first, then a fetch by ids.

### 2.9 Deadlocks (`deadlockIsDetectedAndExactlyOneTransactionLosesThenOrderedLockingAvoidsIt`)

```
T1: lock A ... wants B
T2: lock B ... wants A      → DB detects cycle (PostgreSQL deadlock_timeout=1s) → one victim gets 40P01
```

- Exactly one transaction loses. Spring maps that to `CannotAcquireLockException` / `DeadlockLoserDataAccessException`, both `ConcurrencyFailureException`s.
- **Fix:** a global lock ordering. Always lock accounts in ascending id order. `TransferService` does `min(id)` then `max(id)`, and the second run in the test has no deadlock.
- Also keep transactions short, never hold locks across remote calls, and index FK columns. A missing index forces wider locks.

### 2.10 Chaos datasource (`ChaosDataSource`)

A `DelegatingDataSource` that can be switched per test to:

- **Fail `getConnection()`.** Spring throws `CannotCreateTransactionException`, and nothing is written.
- **Fail `commit()`.** Spring throws `TransactionSystemException` / `DataAccessResourceFailureException`. The **outcome is in doubt**: the DB may or may not have committed. You resolve it with **idempotency keys** (module 07). On retry, the key tells you whether the first attempt landed.
- **Test:** `failureInjection_connectionUnavailableAndCommitFailureLeaveNoPartialWrites`.

---

## 3. Code map

| File | Concept |
|---|---|
| `p03_service/ConnectionProbeService` | Holds connections to exhaust the pool. Shows `REQUIRES_NEW` taking a second connection. |
| `p03_service/IsolationDemoService` | Isolation levels per method |
| `p03_service/TransferService` | Read-modify-write, `FOR UPDATE`, atomic update, optimistic, ordered locking |
| `p03_service/RetryingTransferService` | Retry outside the transaction, with jitter |
| `p03_service/WorkQueueService` | `SKIP LOCKED`, dialect-aware |
| `p01_domain/Customer`, `Account`, `WorkItem` | N+1 fixture, `@Version`, queue item |
| `p04_chaos/ChaosDataSource`, `ChaosConfig` | Failure injection |
| `test/AbstractDbDeepDiveTest` | All scenarios. `H2DbDeepDiveTest` and `PostgresDbDeepDiveTest` (`@Tag("docker")`) extend it. |
| `test/PoolSelfDeadlockTest` | Pool size 1 + `REQUIRES_NEW` |

---

## 4. Pitfalls

1. **Huge pools "for safety".** More connections mean more DB contention and context switching. Throughput often goes *up* when the pool goes *down*.
2. **`connection-timeout` left at 30 s.** Requests hang, and threads pile up behind the pool.
3. **`max-lifetime` above the firewall or PgBouncer idle timeout.** You get random "connection reset" errors.
4. **Testing concurrency on H2 only.** Locking semantics differ, as the `SKIP LOCKED` + `LIMIT` case shows. Run the suite on the real engine with Testcontainers.
5. **Retrying inside `@Transactional`.** The transaction is already rollback-only.
6. **Assuming SERIALIZABLE is "safe" without retries.** It *raises* errors. You must retry.
7. **Remote calls while holding row locks.** Every other writer waits on someone else's network.

---

## 5. Interview Q&A

### Fundamentals

**Q1. What isolation level does PostgreSQL use by default, and what does it allow?**
READ COMMITTED. It allows non-repeatable reads, phantoms and lost updates in read-modify-write code. Each statement sees data committed before that statement started.

**Q2. What is a lost update, and how do you prevent it?**
Two transactions read the same value and both write a derived value, so one change disappears. Prevent it with `SELECT ... FOR UPDATE`, an atomic `UPDATE ... SET x = x + ?`, optimistic `@Version`, or REPEATABLE READ / SERIALIZABLE with retry.

**Q3. Optimistic vs pessimistic locking?**
- **Optimistic** detects conflicts at write time. It holds no locks and suits low contention, but it needs retries.
- **Pessimistic** prevents conflicts by locking at read time. It suits hot rows, but brings blocking, deadlock risk and pool pressure.

**Q4. What is the N+1 problem?**
One query loads N parents, then lazy access fires one query per parent. Detect it with statement counts. Fix it with fetch joins, entity graphs, batch fetching or projections.

**Q5. What does HikariCP's `connection-timeout` do?**
It is the maximum time a thread waits to borrow a connection before an exception. Keep it low (around 1–2 s for APIs), so overload fails fast instead of cascading.

### Intermediate

**Q6. How do you size a connection pool?**
Start small, around `cores × 2` of the DB server, divided across app instances. Measure `pending` and `acquire` times under load and grow only if the DB has headroom. Little's law: connections ≈ throughput × average query time. With 1000 qps × 5 ms, that is 5 connections.

**Q7. Why can `REQUIRES_NEW` deadlock the pool?**
The outer transaction keeps its connection while the inner one needs another. If all connections are held by outer transactions waiting for inner ones, nobody progresses. Size the pool for concurrency × depth, or remove the nesting.

**Q8. How does `SKIP LOCKED` enable a job queue?**
Each worker selects N unclaimed rows `FOR UPDATE SKIP LOCKED`, updates their status, and commits. Rows locked by other workers are invisible to it, so there is no blocking and no double processing. If a worker crashes, its transaction rolls back and the rows become claimable again.

**Q9. How does the database resolve a deadlock, and how do you prevent it?**
The lock manager detects a wait-for cycle and aborts one victim (PostgreSQL 40P01, MySQL 1213). Prevent it with:
- a consistent lock ordering (by account id)
- fewer locks per transaction
- shorter transactions
- indexed FK columns

Retry the victim.

**Q10. When is SERIALIZABLE worth it?**
When invariants span multiple rows and are hard to protect with explicit locks, such as write skew ("sum of limits ≤ cap"). PostgreSQL's SSI is efficient, but you must retry on 40001, and throughput drops under contention.

**Q11. What happens if `commit()` fails with a network error?**
The outcome is unknown, because the DB may have committed. Never blindly retry a non-idempotent operation. Use an idempotency key or a unique business reference. On retry, the duplicate either fails with a unique violation (so it was already done) or succeeds (it was not).

### Senior

**Q12. Design a transfer that is correct under concurrency without global locks.**
1. One DB transaction.
2. Lock both accounts in ascending id order (`FOR UPDATE`), or use conditional atomic updates: `UPDATE ... SET balance = balance - :amt WHERE id = :from AND balance >= :amt`, checking that 1 row changed, then credit.
3. Insert the double-entry postings.
4. Insert the idempotency record.
5. Commit.
6. Retry on `ConcurrencyFailureException` from outside.

For extreme hot spots, shard the account into sub-accounts.

**Q13. A hot merchant account receives 5k credits per second. What do you do?**
- Row-level locking will serialise all of them. Options:
  - **Sub-accounts (counter sharding):** credit one of N sub-rows at random, and sum them for the balance.
  - **Batching:** an append-only ledger with periodic aggregation into the balance.
  - **A single-writer queue:** a Kafka partition per account, applied by one consumer.
- Credits never need the overdraft check, so atomic SQL increments work well.

**Q14. How do you test database concurrency reliably?**
- Use the real engine (Testcontainers), and deterministic interleaving with `CountDownLatch` / `CyclicBarrier` rather than sleeps where possible.
- Assert invariants: total money conserved, no duplicates.
- Count statements.
- Inject faults with a delegating datasource.

This module does all of these.

**Q15. PgBouncer in transaction mode: what breaks?**
Session state does not survive between transactions: server-side prepared statements (with older drivers), `SET` session variables, advisory locks held across transactions, and `LISTEN/NOTIFY`. Configure `prepareThreshold=0`, or use PgBouncer 1.21+ protocol-level prepared statement support.

### Scenario

**Q16. At peak, p99 latency jumps to 30 s and errors say "Connection is not available, request timed out".**
The pool is exhausted:
1. Check `hikaricp.connections.pending` and `active`.
2. Look for long transactions: remote calls inside `@Transactional`, slow queries (`pg_stat_activity`, `pg_stat_statements`), `REQUIRES_NEW` nesting, and leaks (`leak-detection-threshold`).
3. Short-term fixes: lower `connection-timeout` to fail fast, and shed load.
4. Long-term fixes: move remote calls out of transactions, fix slow queries and indexes.

Do not just raise the pool size.

**Q17. Two settlement jobs occasionally deadlock overnight.**
1. Enable `log_lock_waits` and inspect the deadlock log, which shows both statements.
2. Usually the two jobs update the same rows in a different order.
3. Sort the work by key, or partition it so jobs touch disjoint rows.
4. Make the jobs retry the victim.

ShedLock (module 11) prevents two instances of the *same* job.

**Q18. After moving from H2 to PostgreSQL, the batch claimer returns fewer rows. Why?**
The `LIMIT` and `SKIP LOCKED` evaluation order differs between engines. That is exactly the gotcha this module found: H2 applies `LIMIT` first. It is the strongest argument for running integration tests on the production engine.

---

## 6. Hands-on drills

1. Set `maximum-pool-size: 20` and re-run the exhaustion test. What do you need to change?
2. Rewrite `transferOptimistic` as a single conditional `UPDATE` and prove the overdraft is still impossible.
3. Make the deadlock test lock in *descending* order for both transactions. Does it still deadlock?
4. Add `@BatchSize(size = 10)` instead of `@EntityGraph` and assert the new statement count.
