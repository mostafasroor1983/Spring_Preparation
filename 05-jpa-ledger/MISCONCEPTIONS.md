# 05 JPA Ledger: Misconceptions and Advanced Topics

> The persistence context, schema ownership, locking and money columns: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "I must call `save()` after changing an entity."

**Why it fails.** An entity loaded inside a transaction is **managed**. At flush, Hibernate compares it to the snapshot taken at load time and issues the UPDATE itself (dirty checking). Calling `save()` on a managed entity is a no-op at best. At worst, on a detached entity, it is a `merge` that copies stale state over newer data.

```java
@Transactional void credit(String no, BigDecimal amt) {
  Account a = accounts.findByAccountNumber(no).orElseThrow();
  a.credit(amt);
  accounts.save(a);              // Wrong habit: unnecessary for a managed entity
}
// Right: a.credit(amt); and nothing else. The UPDATE happens at commit.
```

**Rule.** Inside a transaction, change managed entities through their methods. Use `save` for *new* entities.

**Proven by:** `AccountRepositorySliceTest.versionStartsAtZeroAndIncrementsOnFlush`

### M2. "`ddl-auto=update` keeps the schema in sync, so migrations are optional."

**Why it fails.** `update` only **adds**. It never renames, drops, backfills or changes types safely. It guesses column types, and it runs differently in every environment. You cannot review it, and you cannot reproduce what production really has.

```yaml
spring.jpa.hibernate.ddl-auto: update      # Wrong
spring.jpa.hibernate.ddl-auto: validate    # Right: Flyway owns the schema, Hibernate only checks the mapping
spring.flyway.enabled: true
```

**Rule.** Flyway (or Liquibase) owns the schema, and `validate` fails startup on any mapping drift.

**Proven by:** `LedgerJpaTest.flywayAppliedAllMigrationsAndHibernateValidatedTheMapping`

### M3. "A `try/catch` around `save()` catches the optimistic-lock failure."

**Why it fails.** SQL is **write-behind**. The UPDATE carrying `WHERE version = ?` runs at flush, which normally happens at **commit**, *after* your method returned. The exception surfaces from the transactional proxy, outside your try block.

```java
@Transactional void update() {
  try { repo.save(account); } catch (OptimisticLockingFailureException e) { retry(); }   // Wrong: never caught here
}
// Right: retry around the transactional method, from a NON-transactional caller (see module 06 RetryingTransferService)
```

**Rule.** Retry whole transactions from the outside, and only idempotent ones.

**Proven by:** `LedgerJpaTest.staleVersionUpdateIsRejected`

### M4. "`@Immutable` makes the ledger tamper-proof."

**Why it fails.** `@Immutable` only stops **Hibernate** from issuing UPDATEs for that entity. Raw SQL, another application, a migration or a DBA can still change rows.

**Rule.** Use defence in depth:
1. `@Immutable` and no setters.
2. Database grants of `INSERT`/`SELECT` only, or a trigger that rejects UPDATE and DELETE.
3. A hash chain to *detect* tampering (module 07).

Correct mistakes with **reversing entries**, never with updates.

**Proven by:** `LedgerJpaTest.ledgerEntriesAreImmutable`

### M5. "Check first, then insert, prevents duplicates."

**Why it fails.** Between "does reference R exist?" and "insert R", another transaction can insert R. Both checks say "no", and both inserts happen. This is a time-of-check-to-time-of-use race.

```java
if (!entries.existsByAccountIdAndReference(id, ref)) entries.save(...);   // Wrong: races

// Right: let the database decide
constraint uk_ledger_reference unique (account_id, reference)            -- the second insert fails atomically
```

**Rule.** Uniqueness belongs to a database constraint. Code checks are only an optimisation.

**Proven by:** `LedgerJpaTest.duplicateReferenceIsBlockedByUniqueConstraint`

### M6. "If the debit fails, the credit already written stays and we fix it later."

**Why it fails.** That leaves money created or destroyed until someone notices. The account update and the ledger insert must be **one** transaction, so they commit or roll back together.

**Rule.** One business operation, one transaction: balance change plus ledger line plus audit.

**Proven by:** `LedgerJpaTest.overdraftIsRejectedAndNothingIsWritten`, `LedgerJpaTest.creditAndDebitAppendLedgerLinesWithBalanceAfter`

### M7. "`NUMERIC` and `BigDecimal` keep whatever scale I give them."

**Why it fails.** The column has a fixed scale. `NUMERIC(19,4)` stores `10.5` as `10.5000`. If the entity does not normalise its scale, values read back differ from values written (`equals` fails), and arithmetic results drift in scale.

```java
this.balance = this.balance.add(amount);              // Wrong: scale follows the operands
this.balance = this.balance.add(amount).setScale(4);  // Right: always matches the column
```

**Rule.** Make the entity scale match the column scale, and add a `CHECK (balance = round(balance, 4))` for writes that bypass the entity.

**Proven by:** `LedgerJpaTest.moneyColumnsKeepFourDecimalScale`

---

## Advanced topics made clear

### A1. `persist` vs `merge` vs `save`, and the assigned-id trap

- `persist(e)`: `e` becomes managed, and an INSERT is queued. Detached input throws.
- `merge(e)`: loads or creates a managed copy, copies `e`'s state onto it, and returns **the copy**. `e` stays detached.
- `save(e)`: `persist` if `isNew(e)`, else `merge`. `isNew` means a null id, or a null/zero version for primitives.

**The trap (hit in module 07).** With an *assigned* id, such as a String key, `isNew` is false, so `save` merges. A duplicate silently turns into a SELECT followed by an UPDATE, with no unique violation. Fix it with `Persistable#isNew`, `em.persist`, or a `@Version`.

### A2. Optimistic vs pessimistic, as two sentences

- **Optimistic (`@Version`):** "assume no conflict, detect it at write time": `UPDATE ... WHERE id=? AND version=?` returning 0 rows means stale. Cheap, but you need retries.
- **Pessimistic (`SELECT ... FOR UPDATE`):** "prevent conflict by locking at read time". Correct for hot rows, but it blocks and can deadlock, so set a lock timeout.

**Proven by:** `AccountRepositorySliceTest.pessimisticFinderReturnsTheRow`, `LedgerJpaTest.staleVersionUpdateIsRejected`

### A3. Why `IDENTITY` ids disable batching

Hibernate needs each entity's id at `persist` time. With `IDENTITY`, the only way to get it is to execute the INSERT immediately, so there is nothing left to batch. `SEQUENCE` with `allocationSize=50` pre-fetches 50 ids, so 50 INSERTs go in one JDBC batch. That matters for nightly ledgers with millions of rows.

---

## Takeaway

1. Managed entities save themselves. Write-behind means errors appear at flush or commit.
2. Flyway owns the schema, and `validate` guards the mapping.
3. Uniqueness and immutability are database guarantees. Code-level checks only help.
4. Balance and ledger change in one transaction, at the column's scale.
