# 05 JPA Ledger: Interview Guide

> JPA and Hibernate fundamentals, the persistence context, Flyway migrations, `ddl-auto=validate`, optimistic and pessimistic locking, an immutable append-only ledger, and money in the database.
> Code: `com.fintech.jpa` · Run: `mvn -q test -pl 05-jpa-ledger`

---

## 1. The 60-second pitch

- **Flyway owns the schema.** Hibernate only *validates* the mapping against it.
- **Balance changes are atomic.** Each change is an optimistically locked `UPDATE accounts` plus an `INSERT` into an append-only `ledger_entries` table, in one transaction.
- **Each ledger line carries `balance_after`.** A reconciliation query can therefore prove that `opening + Σ(credits − debits) = balance`.
- **The database enforces the important rules:**
  - `NUMERIC(19,4)` for money
  - `CHECK amount > 0`
  - a unique `(account_id, reference)` index as an idempotency guard
  - a foreign key from each entry to its account

---

## 2. Core concepts in depth

### 2.1 Persistence context (first-level cache)

The `EntityManager` (Hibernate `Session`) tracks every entity it loaded or persisted.

| Behaviour | Consequence |
|---|---|
| Identity guarantee | `em.find(Account.class, 1)` twice returns the **same** instance in one transaction. |
| Dirty checking | At flush, Hibernate compares each managed entity to its snapshot and issues `UPDATE`s. So `account.credit(x)` in `LedgerService` needs **no** `save()` call. |
| Write-behind | SQL is queued until flush: commit, a JPQL query touching the table (`FlushMode.AUTO`), or an explicit `em.flush()`. |
| Lifecycle | new (transient) → managed (`persist`) → detached (transaction or context closed) → removed. |

### 2.2 `persist` vs `merge` vs Spring Data `save`

- **`persist(e)`** makes `e` managed and schedules an INSERT. It throws if the entity is detached.
- **`merge(e)`** copies the state of `e` onto a managed instance (loading it with a SELECT if needed) and returns *that* instance. The argument stays detached.
- **`save(e)`** calls `isNew(e)`. That is true when the id is null, or the version is null or 0 for a primitive. New entities go to `persist`, everything else to `merge`.
  - **Trap (module 07):** with an *assigned* id, `isNew` is false, so `save` calls `merge`. Merge does a SELECT and, if a row exists, an UPDATE. A duplicate key silently becomes an update. Fix it with `Persistable#isNew`, or call `em.persist` directly.

### 2.3 Flyway and `ddl-auto=validate`

```
src/main/resources/db/migration/
  V1__create_accounts.sql        NUMERIC(19,4), CHECK scale, unique account_number, version column
  V2__create_ledger_entries.sql  FK, CHECK type/amount>0, UNIQUE(account_id, reference), index (account_id, created_at)
  V3__seed_demo_accounts.sql
```

- Flyway records each applied version and checksum in `flyway_schema_history`. Editing an applied script fails startup with a checksum mismatch, which is what you want.
- `ddl-auto=validate` makes Hibernate compare the entity mapping to the actual columns, and fail startup on any mismatch. During development it caught a `char(3)` vs `varchar(3)` difference on `currency`.
- **Never** use `update` or `create` in a shared environment. They cannot rename, cannot backfill, and drop nothing safely.

### 2.4 Optimistic locking (`@Version`)

```sql
update accounts set balance=?, version=? where id=? and version=?   -- 0 rows => stale
```

- Hibernate increments the version on every update of the entity.
- If the update matches 0 rows, Hibernate throws `StaleObjectStateException` / `OptimisticLockException`. Spring translates that to `ObjectOptimisticLockingFailureException`, a `ConcurrencyFailureException`.
- **Test:** `staleVersionUpdateIsRejected` loads the same account in two transactions, commits one, then commits the stale one.
- **Retry policy (module 06):** retry the *whole* transaction from outside the transactional bean, with backoff and jitter, and only if the operation is idempotent.

### 2.5 Pessimistic locking

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select a from Account a where a.accountNumber = :number")
Optional<Account> findByAccountNumberForUpdate(String number);   // SELECT ... FOR UPDATE
```

The lock is held until commit. Bound the wait with `jakarta.persistence.lock.timeout` (in ms). Pessimistic locking is the right choice for **hot rows**, such as a merchant settlement account credited thousands of times per minute. Optimistic retries would thrash on such a row.

### 2.6 Immutable ledger

- `LedgerEntry` is `@org.hibernate.annotations.Immutable` and has no setters. Hibernate never issues UPDATEs for it, and dirty checking skips it.
- **Test:** `ledgerEntriesAreImmutable` changes a field through test access and shows the row is unchanged after flush.
- **Defence in depth:** the application's DB user gets only `INSERT, SELECT` on `ledger_entries`, or a trigger rejects UPDATE and DELETE. JPA annotations do not stop raw SQL or a DBA.
- **Corrections are new entries,** for example a reversal with a reference to the original. You never edit history.

### 2.7 Money in the database

| Choice | Why |
|---|---|
| `NUMERIC(19,4)` | Exact decimal. 4 decimal places cover FX rates and crypto dust, plus rounding headroom for 2-decimal currencies. |
| `CHECK (balance = round(balance, 4))` | Rejects higher scale written by raw SQL. |
| `BigDecimal` + `setScale(4)` in the entity | A consistent scale, so `equals` works in tests and logs are stable (`moneyColumnsKeepFourDecimalScale`). |
| `compareTo` for comparisons | `100.0` vs `100.00` are not `equals`. |
| Never `float`/`double` | Binary floating point cannot represent 0.1. |

### 2.8 Configuration that matters

```yaml
spring:
  jpa:
    open-in-view: false            # no connection pinned to the HTTP request
    hibernate.ddl-auto: validate
    properties.hibernate:
      jdbc.time_zone: UTC
      # jdbc.batch_size: 50 / order_inserts: true  (needs SEQUENCE ids)
  flyway.enabled: true
```

---

## 3. Code map

| File | Concept | Test |
|---|---|---|
| `db/migration/V1..V3` | Schema, constraints, seed | `flywayAppliedAllMigrationsAndHibernateValidatedTheMapping` |
| `p01_domain/Account` | Rich entity, `@Version`, invariants in methods (`debit` checks funds and status) | `overdraftIsRejectedAndNothingIsWritten`, `staleVersionUpdateIsRejected` |
| `p01_domain/LedgerEntry` | `@Immutable`, `balance_after` | `ledgerEntriesAreImmutable`, `creditAndDebitAppendLedgerLinesWithBalanceAfter` |
| `p02_repo/AccountRepository` | Derived query, `PESSIMISTIC_WRITE` | `pessimisticFinderReturnsTheRow` |
| `p02_repo/LedgerEntryRepository` | JPQL `CASE` aggregate `netMovement` | `LedgerService.reconciles` |
| `p03_service/LedgerService` | One transaction: update + insert | `LedgerJpaTest` |
| (DB constraint) | `UNIQUE(account_id, reference)` | `duplicateReferenceIsBlockedByUniqueConstraint` |

**Slices:** `AccountRepositorySliceTest` uses `@DataJpaTest`. That loads only JPA, Flyway and an embedded DB, and runs each test in a rolled-back transaction. `versionStartsAtZeroAndIncrementsOnFlush` shows that you need `flush()` to see SQL effects inside such a test.

---

## 4. Pitfalls

1. **`@Transactional` on tests hides bugs.** The test never commits, so it never flushes. Constraint violations and lazy-loading errors can go unnoticed. Call `flush()`, or use non-transactional integration tests for commit behaviour.
2. **Open Session in View.** Lazy loads in the JSON serialiser cause N+1, keep the connection for the whole request, and exhaust the pool.
3. **`IDENTITY` ids disable JDBC batching.** Hibernate has to INSERT immediately to learn each id. Use `SEQUENCE` with a pooled optimiser (`allocationSize=50`) for bulk ledgers.
4. **`equals`/`hashCode` on a generated id.** The id is null before persist, so an entity inside a `HashSet` "disappears" after persist. Use a natural key (`accountNumber`), or a constant `hashCode` with id-based `equals`.
5. **`CascadeType.ALL` / `REMOVE` on `@ManyToOne`.** Deleting a child deletes the parent.
6. **Bidirectional `toString` / Lombok `@Data` on entities.** Causes stack overflows and triggers lazy loads.
7. **Setting `@Version` manually,** or exposing it in DTOs without `If-Match` semantics.
8. **Long transactions with optimistic locking.** The conflict window grows. Keep transactions short.

---

## 5. Interview Q&A

### Fundamentals

**Q1. JPA vs Hibernate vs Spring Data JPA?**
JPA (Jakarta Persistence) is the specification. Hibernate is an implementation of it. Spring Data JPA builds repository abstractions on top, giving derived queries, paging and auditing. Spring's `JpaTransactionManager` binds the `EntityManager` to the transaction.

**Q2. What is dirty checking?**
At flush, Hibernate compares each managed entity's current state with the snapshot taken at load time, and issues UPDATEs for the differences. You do not call `save` on managed entities.

**Q3. When does Hibernate flush?**
- Before commit.
- Before a query whose results could be affected (`FlushMode.AUTO`).
- On an explicit `flush()`.

`readOnly=true` sets `FlushMode.MANUAL`.

**Q4. `FetchType.LAZY` vs `EAGER`?**
LAZY loads an association on first access, through a proxy or collection wrapper. EAGER loads it immediately, often with extra queries. Default everything to LAZY, and fetch what each use case needs explicitly. `@ManyToOne` and `@OneToOne` are EAGER by default, so override them.

**Q5. What is `LazyInitializationException`?**
Accessing a lazy association after the persistence context has closed, usually in a controller or serialiser. Fix it with fetch joins, `@EntityGraph` or DTO projections. Do not enable OSIV to fix it.

**Q6. Why Flyway instead of `ddl-auto=update`?**
Versioned, reviewable SQL. It can do renames, backfills and data migrations, behaves the same in every environment, and has a checksum audit trail. `update` cannot rename or drop columns, guesses types, and is not repeatable.

### Intermediate

**Q7. How does `@Version` prevent lost updates?**
The UPDATE includes `WHERE version = :read_version` and increments it. A concurrent writer who read the same version updates 0 rows and gets an exception, instead of overwriting the first writer's change.

**Q8. Optimistic or pessimistic locking for an account balance?**
- **Optimistic:** retail accounts, low contention, user-driven.
- **Pessimistic `FOR UPDATE`** with a lock timeout and consistent lock ordering: hot accounts such as merchant settlement or fee pools.
- **For extremely hot accounts:** an atomic `UPDATE ... SET balance = balance + ?`, or sharded sub-accounts that are summed (module 08).

**Q9. How do you guarantee that a ledger cannot be edited?**
- `@Immutable` and no setters at the application level.
- `INSERT`/`SELECT`-only grants, or a trigger rejecting UPDATE and DELETE, at the DB level.
- Hash chaining for tamper evidence (module 07).
- WORM storage or archival for audit.

Corrections are reversal entries.

**Q10. How do you model money in an entity?**
`BigDecimal` with fixed precision and scale matching the column, plus an ISO currency code. Better still, a `Money` value object (`@Embeddable` with amount and currency) whose operations refuse to mix currencies.

**Q11. What does `@Transactional(readOnly=true)` change with JPA?**
- Flush mode becomes MANUAL, with no dirty-check overhead (Hibernate can also skip snapshots via a read-only session).
- `Connection.setReadOnly(true)` is called, which PostgreSQL enforces.
- A routing datasource can send the query to a replica (module 08).

**Q12. How do you write zero-downtime schema migrations?**
Expand/contract:
1. Add a nullable column or new table (expand).
2. Deploy code that writes both and reads the old.
3. Backfill.
4. Deploy code that reads the new.
5. Stop writing the old.
6. Drop it (contract), in a later release.

Never rename a column in place. Create indexes with `CONCURRENTLY` on PostgreSQL. Run migrations as a separate job, not from every pod.

### Senior

**Q13. Balance column vs deriving the balance from the ledger?**
- **A stored balance** is fast to read and easy to lock, but it is a second source of truth. Reconcile it continuously (`reconciles()` here).
- **A derived balance** (sum of entries) is always correct but O(n). Mitigate with periodic snapshots: balance as of entry N, plus the sum since then.
- Event sourcing (module 08) is the extreme form of the derived approach. Most banks keep both and reconcile.

**Q14. Bulk-inserting 1M ledger lines a night: how do you make JPA fast?**
- `SEQUENCE` ids with `allocationSize` aligned to `hibernate.jdbc.batch_size=50`, plus `order_inserts=true`.
- `StatelessSession`, or `em.flush()` + `em.clear()` every N records to bound memory.
- Or skip JPA entirely: `JdbcTemplate.batchUpdate` or PostgreSQL `COPY`.
- Disable second-level caching for the job, and commit in chunks (Spring Batch).

**Q15. How do you handle "insert if absent" safely?**
Rely on a unique constraint, not on check-then-insert. That has a race between the check and the insert. Use `INSERT ... ON CONFLICT DO NOTHING`, or catch the duplicate-key exception **outside** the transaction (module 07 `DuplicateKeys`) and treat it as "already done".

**Q16. Why might `ObjectOptimisticLockingFailureException` appear at commit rather than at `save()`?**
Write-behind. The UPDATE is only executed at flush, which happens at commit. Retry logic must therefore wrap the transactional method from the outside. A `try/catch` around `save()` inside the method catches nothing.

### Scenario

**Q17. Reconciliation shows a balance that is 0.01 higher than the ledger sum. Investigate.**
1. Find the first entry where `balance_after` diverges from the running sum.
2. Check for writes outside the service: raw SQL scripts, a second application, or migrations.
3. Check for rounding: a `double` somewhere, or a different scale.
4. Check for concurrent updates without versioning, if `@Version` was ever bypassed through JPQL bulk updates. Those skip versioning unless you use `VERSIONED`.

Then fix the root cause, write a correcting ledger entry (never an UPDATE), and add an alert.

**Q18. A client retries a credit after a timeout. How does the schema protect you?**
`UNIQUE(account_id, reference)` makes the second insert fail, so the whole transaction rolls back and the balance update is undone too. The service maps the duplicate to "already applied" and returns the original result (`duplicateReferenceIsBlockedByUniqueConstraint`).

**Q19. Startup fails with `Schema-validation: wrong column type encountered in column [currency]`.**
`ddl-auto=validate` is doing its job: the entity says `varchar(3)` and the database has `char(3)`, or the reverse. Fix the migration or the mapping (`columnDefinition`, or the `length` attribute). Do not switch to `update`.

---

## 6. Hands-on drills

1. Change the ids to `SEQUENCE` with `allocationSize=50`, enable batching, and count statements with Hibernate statistics.
2. Add a `reverse(entryId)` operation that writes a compensating entry. Assert that reconciliation still holds.
3. Write a test that does a JPQL bulk `update Account set balance = 0` and show that `@Version` is not incremented.
4. Add a `Money` `@Embeddable` and refactor `Account`.
