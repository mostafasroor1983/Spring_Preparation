# 05 JPA: Flyway, `@Version`, immutable ledger

**Package:** `com.fintech.jpa` · **Run:** `mvn -q test -pl 05-jpa-ledger`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

## What is in here

| Piece | Demonstrates |
|---|---|
| `db/migration/V1..V3` | Flyway 10 versioned migrations: `NUMERIC(19,4)` money, check constraints, unique `(account_id, reference)` idempotency guard, seed data. |
| `p01_domain/Account` | Rich entity (no setters), `@Version` optimistic locking, domain exceptions. |
| `p01_domain/LedgerEntry` | `@Immutable` append-only journal line with `balance_after`. |
| `p02_repo/*` | Derived queries, `@Lock(PESSIMISTIC_WRITE)`, JPQL aggregate for reconciliation. |
| `p03_service/LedgerService` | One transaction = account update + ledger insert; reconciliation check. |
| Tests | `@SpringBootTest` with real transactions (stale version, immutability, scale, constraints) and a `@DataJpaTest` slice. |

Key configuration: `spring.jpa.hibernate.ddl-auto=validate` + `spring.flyway.enabled=true`. Hibernate never creates or alters tables; it only verifies the mapping. `open-in-view=false` so no connection is pinned to an HTTP thread.

## Trade-offs

| Decision | Pro | Con |
|---|---|---|
| Flyway vs Liquibase | Plain SQL, DBA-reviewable, simple versioning | Rollbacks are paid/manual: write forward-only, backward-compatible migrations (expand/contract) |
| Optimistic (`@Version`) | No locks held, scales for low contention | Retry logic needed; hot rows (a merchant settlement account) thrash |
| Pessimistic (`FOR UPDATE`) | Simple, correct under contention | Blocks, risks deadlocks and pool exhaustion; lock ordering required |
| `@Immutable` ledger | Hibernate cannot issue UPDATE; cheap dirty-checking | Still needs DB-level guard (no UPDATE grant / trigger) against raw SQL |
| `IDENTITY` ids | Simple, DB-generated | Disables JDBC batch inserts in Hibernate; use `SEQUENCE` + `pooled` optimizer for bulk ledgers |
| `balance` column + ledger | O(1) balance reads | Two sources of truth: reconcile periodically (`netMovement`) or derive balance from ledger with snapshots (module 08 event sourcing) |

## Interview Q&A

**Q: How does `@Version` work?** Hibernate adds `and version = ?` to the UPDATE and increments the column. 0 rows updated => `StaleObjectStateException` => Spring `ObjectOptimisticLockingFailureException`. Works with any column type (`long`, `Instant`); never set it manually.

**Q: `persist` vs `merge` vs `save`?** `save` calls `persist` for new entities (id null / version null) and `merge` otherwise. `merge` copies state onto a managed instance and returns it; the argument stays detached. Use the return value.

**Q: Why `open-in-view=false`?** OSIV keeps the `EntityManager` (and a DB connection) open for the whole request, hiding lazy-loading problems and starving the pool under load. Load what you need in the service with fetch joins or DTO projections.

**Q: How do you avoid N+1?** `join fetch`, `@EntityGraph`, `default_batch_fetch_size`, or DTO projections. Verify with Hibernate statistics in a test (module 06).

**Q: Why `IDENTITY` hurts batching?** Hibernate must execute the INSERT immediately to learn the id, so it cannot defer and batch. `SEQUENCE` with `allocationSize` lets it pre-allocate ids and batch 50 inserts in one round-trip.

**Q: Flyway in production?** Run migrations as a separate job/init container before rollout, not from every pod at startup; `validate-on-migrate` and `out-of-order=false`; expand/contract for zero-downtime schema changes; never edit an applied migration (checksum mismatch).

**Q: `equals/hashCode` on entities?** Use the business key or the id once assigned; never include mutable fields; be careful with `HashSet` before the id is generated.

**Q: What does `@Transactional(readOnly = true)` do with JPA?** Sets `FlushMode.MANUAL` (no dirty-check/flush), passes the read-only hint to the connection (PostgreSQL enforces), and can route to a replica.
