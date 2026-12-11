# 06 DB deep dive: HikariCP, propagation, isolation, locking, SKIP LOCKED, N+1, deadlocks

**Package:** `com.fintech.db` · **Run:** `mvn -q test -pl 06-db-deep-dive` (H2) · `mvn test -pl 06-db-deep-dive -Ptestcontainers` (PostgreSQL 16 in Docker)

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

The whole scenario suite lives in `AbstractDbDeepDiveTest` and runs twice: `H2DbDeepDiveTest` (default) and `PostgresDbDeepDiveTest` (`@Tag("docker")`). Failure injection comes from `p04_chaos/ChaosDataSource`, a `DelegatingDataSource` toggled per test.

| Scenario | Test | What you should be able to say |
|---|---|---|
| Pool exhaustion | `hikariPoolExhaustionFailsFastAfterConnectionTimeout` | `connection-timeout` turns a hang into a fast failure; size pools with `connections = cores * 2 + spindles`, not "as many as threads". |
| REQUIRES_NEW cost | `requiresNewBorrowsASecondConnection...` | The suspended outer tx keeps its connection; nested REQUIRES_NEW needs pool >= concurrency x depth. `PoolSelfDeadlockTest` reproduces the self-deadlock with pool size 1. |
| Non-repeatable read | `nonRepeatableRead...` | READ COMMITTED re-reads see other commits; REPEATABLE READ snapshots at first read. |
| Lost update | `lostUpdateWithReadModifyWriteAndTwoFixes` | Read-modify-write loses increments. Fixes: `SELECT ... FOR UPDATE`, atomic `SET x = x + ?`, or `@Version`. |
| Optimistic locking + retry | `optimisticConflictsAreDetectedAndRetried...` | Retry outside the transactional bean, on `ConcurrencyFailureException`, with backoff + jitter, only for idempotent operations. |
| Pessimistic lock | `pessimisticLockMakesTheSecondWriterWait` | Lock held until commit; set `jakarta.persistence.lock.timeout` / `LOCK_TIMEOUT`; keep transactions short. |
| SKIP LOCKED | `skipLockedHandsDisjointBatches...` | DB as a work queue: `ORDER BY id LIMIT n FOR UPDATE SKIP LOCKED`; workers never block each other. |
| N+1 | `nPlusOneIsVisibleInStatistics...` | Count statements with Hibernate `Statistics`; fix with `@EntityGraph` / `join fetch` / batch size / projections. |
| Deadlock | `deadlockIsDetected...` | DB kills one victim (SQLSTATE 40P01 / 40001); fix with global lock ordering, shorter transactions, retries. |
| Chaos | `failureInjection_...` | Acquisition failure -> `CannotCreateTransactionException`; commit failure -> `TransactionSystemException`, in-doubt outcome handled by idempotency keys. |

## Isolation levels cheat sheet (PostgreSQL)

| Level | Dirty read | Non-repeatable read | Phantom | Serialization anomaly | Notes |
|---|---|---|---|---|---|
| READ UNCOMMITTED | no (PG treats as RC) | yes | yes | yes | |
| READ COMMITTED (default) | no | yes | yes | yes | Each statement sees a fresh snapshot |
| REPEATABLE READ | no | no | no (PG) | yes | Writers to rows changed since snapshot get `could not serialize access` |
| SERIALIZABLE | no | no | no | no | SSI; retry on 40001 |

MySQL InnoDB default is REPEATABLE READ with gap locks; Oracle has no READ UNCOMMITTED / REPEATABLE READ (uses SERIALIZABLE + READ COMMITTED).

## Trade-offs

| Topic | Choose when |
|---|---|
| Optimistic | Low contention, user-facing edits, read-mostly; must be able to retry or report conflict |
| Pessimistic | Hot rows (settlement, inventory), short critical sections, strict ordering available |
| Atomic SQL | Counters/balances with no invariant beyond the row itself (still check constraints for overdraft) |
| SKIP LOCKED queue | Modest throughput, transactional enqueue with business data, no extra infra; move to Kafka when fan-out/replay/retention matter |
| Big pool | Many slow queries / high latency DB; costs memory and DB connections (PG ~ 10 MB each) |
| Small pool | Short queries; prevents DB overload and makes contention visible early |

## Interview Q&A

**Q: How do you size HikariCP?** Start with `cores * 2` on the DB side, measure p99 wait via `hikaricp.connections.pending`/`acquire`, keep `connection-timeout` low, set `max-lifetime` below the DB/proxy idle timeout, enable `leak-detection-threshold` in staging.

**Q: Where does `@Transactional(readOnly = true)` matter?** Hibernate skips dirty checking/flush, PostgreSQL rejects writes, routing datasources can pick a replica (module 08). It does not magically make the connection faster.

**Q: Difference between `FOR UPDATE`, `FOR NO KEY UPDATE`, `FOR SHARE`, `SKIP LOCKED`, `NOWAIT`?** Exclusive row lock; weaker exclusive that does not block FK checks; shared read lock; skip rows others hold; fail immediately instead of waiting.

**Q: How do you debug a deadlock in production?** PostgreSQL logs both queries with `deadlock_timeout`/`log_lock_waits`; look for inconsistent lock order across code paths, long transactions holding locks across remote calls, missing indexes on FK columns (causing table-level locks on parent updates).

**Q: Why can N+1 hide in tests?** Tiny datasets make it fast; assert on statement counts (`Statistics.getPrepareStatementCount`) or use a datasource proxy (`datasource-proxy`, `p6spy`) with assertions.
