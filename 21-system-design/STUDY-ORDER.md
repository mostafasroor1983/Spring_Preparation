# 21-system-design: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.systemdesign` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [07-transaction-integrity](../07-transaction-integrity/STUDY-ORDER.md), [08-data-scaling](../08-data-scaling/STUDY-ORDER.md), [10-outbox-saga](../10-outbox-saga/STUDY-ORDER.md), [12-resilience](../12-resilience/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Core["Core"]
    p01_capacity["01 Capacity estimation"]
  end
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_capacity` | Capacity estimation | TPS, storage with replication, Little's law, availability in series and parallel | n/a | n/a | n/a | `CapacityEstimatorTest`, `DesignDocsTest` |

Module root `com.fintech.systemdesign`: `SystemDesignApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Core

- [ ] **01 Capacity estimation** (`p01_capacity`): CapacityEstimatorTest green; estimate a design by hand, then check it against designs/NN-*.md.
