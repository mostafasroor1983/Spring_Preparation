# 07-transaction-integrity: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.integrity` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [04-spring-internals](../04-spring-internals/STUDY-ORDER.md), [06-db-deep-dive](../06-db-deep-dive/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_support["01 Shared persistence support"]
    p02_audit["02 Hash-chained audit trail"]
  end
  subgraph Core["Core"]
    p03_ledger["03 Double-entry ledger"]
    p04_reconciliation["04 Reconciliation"]
    p05_idempotency["05 Idempotency keys"]
  end
  subgraph Advanced["Advanced"]
    p06_effects["06 Exactly-once effects"]
    p07_twopc["07 2PC vs saga"]
  end
  p02_audit --> p03_ledger
  p01_support --> p05_idempotency
  p03_ledger --> p05_idempotency
  p01_support --> p06_effects
  p03_ledger --> p06_effects
  p03_ledger -.-> p04_reconciliation
  p05_idempotency -.-> p06_effects
  p03_ledger -.-> p07_twopc
  p05_idempotency -.-> p07_twopc
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_support` | Shared persistence support | duplicate-key detection across Spring and Hibernate exception types | n/a | n/a | `05`, `06` | `KeyClaimsTest`, `PostgresKeyClaimsTest` |
| 02 | `p02_audit` | Hash-chained audit trail | SHA-256 chain, MANDATORY propagation, chain-head lock, unique prev_hash | n/a | n/a | `03` | `AuditChainBatchingTest`, `AuditTrailAndReconciliationTest`, `DoubleEntryLedgerTest` |
| 03 | `p03_ledger` | Double-entry ledger | journals that balance, normal sides, ordered pessimistic locking, immutable postings | `02` | n/a | `04`, `05`, `06`, `07` | `AuditChainBatchingTest`, `AuditTrailAndReconciliationTest`, `DoubleEntryLedgerTest`, `ExactlyOnceEffectsTest`, `IdempotencyTest` |
| 04 | `p04_reconciliation` | Reconciliation | journal balance, account vs postings, trial balance | n/a | `03` (checks the invariants the ledger promises) | n/a | `AuditTrailAndReconciliationTest` |
| 05 | `p05_idempotency` | Idempotency keys | reserve/execute/complete, request hash, owner-token fencing, stale takeover, in-doubt safety | `01`, `03` | n/a | `06`, `07` | `IdempotencyTest` |
| 06 | `p06_effects` | Exactly-once effects | processed-message table in the same transaction as the effect | `01`, `03` | `05` (the same 'record it with the effect' idea, applied to messages) | n/a | `ExactlyOnceEffectsTest` |
| 07 | `p07_twopc` | 2PC vs saga | prepare/commit, in-doubt participants, compensation in reverse order | n/a | `03` (what atomicity means for money); `05` (saga steps must be idempotent) | n/a | `TwoPcVsSagaTest` |

Module root `com.fintech.integrity`: `ClockConfig`, `IntegrityApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Shared persistence support** (`p01_support`): Explain why em.flush() throws Hibernate's ConstraintViolationException, not Spring's.
- [ ] **02 Hash-chained audit trail** (`p02_audit`): auditChainVerifiesAndDetectsTampering and failureInjection_concurrentPostingsNeverForkTheChain green.

### Stage 2: Core

- [ ] **03 Double-entry ledger** (`p03_ledger`): DoubleEntryLedgerTest green; post a transfer-with-fee journal on paper.
- [ ] **04 Reconciliation** (`p04_reconciliation`): reconciliationIsCleanAfterNormalPostingsAndFlagsInjectedDrift green.
- [ ] **05 Idempotency keys** (`p05_idempotency`): IdempotencyTest green; walk through a crash after reserve and an in-doubt commit.

### Stage 3: Advanced

- [ ] **06 Exactly-once effects** (`p06_effects`): ExactlyOnceEffectsTest green; explain effectively-once vs exactly-once delivery.
- [ ] **07 2PC vs saga** (`p07_twopc`): TwoPcVsSagaTest green; argue when 2PC is still acceptable.
