# 04-spring-internals: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.internals` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [01-boot-foundations](../01-boot-foundations/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_lifecycle["01 Bean lifecycle and post-processors (Q1-Q10)"]
  end
  subgraph Core["Core"]
    p02_proxy["02 Proxies and AOP (Q11-Q19)"]
  end
  subgraph Advanced["Advanced"]
    p03_tx["03 @Transactional semantics (Q20-Q30)"]
  end
  p01_lifecycle -.-> p02_proxy
  p02_proxy -.-> p03_tx
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_lifecycle` | Bean lifecycle and post-processors (Q1-Q10) | instantiation → injection → Aware → BPP before/after → destroy, scopes, events | n/a | n/a | `02` | `Q01to10LifecycleTest` |
| 02 | `p02_proxy` | Proxies and AOP (Q11-Q19) | JDK vs CGLIB proxies, self-invocation, aspect order, @Async, @Cacheable, method validation | n/a | `01` (proxies are created in BeanPostProcessor.postProcessAfterInitialization) | `03` | `Q11to19ProxyTest` |
| 03 | `p03_tx` | @Transactional semantics (Q20-Q30) | rollback rules, propagation, rollback-only, NESTED savepoints, transactional events | n/a | `02` (@Transactional is proxy advice: self-invocation and final/private rules apply) | n/a | `Q20to30TransactionalTest` |

Module root `com.fintech.internals`: `InternalsApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Bean lifecycle and post-processors (Q1-Q10)** (`p01_lifecycle`): Recite the lifecycle order; Q01to10LifecycleTest green.

### Stage 2: Core

- [ ] **02 Proxies and AOP (Q11-Q19)** (`p02_proxy`): Q11to19ProxyTest green; explain why final methods see null fields.

### Stage 3: Advanced

- [ ] **03 @Transactional semantics (Q20-Q30)** (`p03_tx`): Q20to30TransactionalTest green; explain UnexpectedRollbackException without notes.
