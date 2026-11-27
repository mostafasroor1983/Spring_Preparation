# 06-db-deep-dive: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.db` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [05-jpa-ledger](../05-jpa-ledger/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_domain["01 Fixtures: accounts, customers, work items"]
    p02_repo["02 Repositories with lock modes and entity graphs"]
  end
  subgraph Core["Core"]
    p03_service["03 Concurrency scenarios: isolation, locking, queues, deadlocks"]
  end
  subgraph Advanced["Advanced"]
    p04_chaos["04 Failure injection at the DataSource"]
  end
  p01_domain --> p02_repo
  p01_domain --> p03_service
  p02_repo --> p03_service
  p03_service -.-> p04_chaos
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_domain` | Fixtures: accounts, customers, work items | @Version entity, lazy association (N+1 fixture), queue item | n/a | n/a | `02`, `03` | `AbstractDbDeepDiveTest` |
| 02 | `p02_repo` | Repositories with lock modes and entity graphs | @Lock, @EntityGraph, native SKIP LOCKED queries | `01` | n/a | `03` | `AbstractDbDeepDiveTest` |
| 03 | `p03_service` | Concurrency scenarios: isolation, locking, queues, deadlocks | HikariCP exhaustion, REQUIRES_NEW cost, anomalies, retries outside the transaction, ordered locking | `01`, `02` | n/a | `04` | `AbstractDbDeepDiveTest` |
| 04 | `p04_chaos` | Failure injection at the DataSource | DelegatingDataSource faults, in-doubt commits | n/a | `03` (breaks the transactions those services run) | n/a | `AbstractDbDeepDiveTest` |

Module root `com.fintech.db`: `DbDeepDiveApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Fixtures: accounts, customers, work items** (`p01_domain`): Explain what each entity is used to demonstrate.
- [ ] **02 Repositories with lock modes and entity graphs** (`p02_repo`): Explain FOR UPDATE vs FOR NO KEY UPDATE vs SKIP LOCKED vs NOWAIT.

### Stage 2: Core

- [ ] **03 Concurrency scenarios: isolation, locking, queues, deadlocks** (`p03_service`): H2DbDeepDiveTest green (and PostgresDbDeepDiveTest with Docker); size a pool with Little's law.

### Stage 3: Advanced

- [ ] **04 Failure injection at the DataSource** (`p04_chaos`): failureInjection_connectionUnavailableAndCommitFailureLeaveNoPartialWrites green; explain why an in-doubt commit needs an idempotency key.
