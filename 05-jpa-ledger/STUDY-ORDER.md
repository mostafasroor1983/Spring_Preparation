# 05-jpa-ledger: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.jpa` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [04-spring-internals](../04-spring-internals/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_domain["01 Entities: rich model, @Version, immutable ledger"]
  end
  subgraph Core["Core"]
    p02_repo["02 Repositories: derived queries, locks, aggregates"]
    p03_service["03 Atomic balance update + ledger insert"]
  end
  p01_domain --> p02_repo
  p01_domain --> p03_service
  p02_repo --> p03_service
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_domain` | Entities: rich model, @Version, immutable ledger | Flyway-owned schema validated by Hibernate, optimistic locking, @Immutable | n/a | n/a | `02`, `03` | `AccountRepositorySliceTest`, `LedgerJpaTest` |
| 02 | `p02_repo` | Repositories: derived queries, locks, aggregates | Spring Data derived queries, PESSIMISTIC_WRITE, JPQL CASE aggregate | `01` | n/a | `03` | `AccountRepositorySliceTest`, `LedgerJpaTest` |
| 03 | `p03_service` | Atomic balance update + ledger insert | one transaction for update and append, reconciliation check | `01`, `02` | n/a | n/a | `LedgerJpaTest` |

Module root `com.fintech.jpa`: `JpaLedgerApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Entities: rich model, @Version, immutable ledger** (`p01_domain`): staleVersionUpdateIsRejected and ledgerEntriesAreImmutable green.

### Stage 2: Core

- [ ] **02 Repositories: derived queries, locks, aggregates** (`p02_repo`): AccountRepositorySliceTest green; explain persist vs merge vs save.
- [ ] **03 Atomic balance update + ledger insert** (`p03_service`): LedgerJpaTest green; explain why the unique (account_id, reference) constraint is an idempotency guard.
