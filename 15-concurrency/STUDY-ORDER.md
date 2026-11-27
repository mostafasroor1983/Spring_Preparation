# 15-concurrency: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.concurrency` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [06-db-deep-dive](../06-db-deep-dive/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_safety["01 Thread-safety fundamentals"]
  end
  subgraph Core["Core"]
    p02_transfer["02 Deadlock-safe transfers"]
    p03_async["03 CompletableFuture composition"]
  end
  subgraph Advanced["Advanced"]
    p04_vthreads["04 Virtual threads"]
  end
  p01_safety -.-> p02_transfer
  p03_async -.-> p04_vthreads
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_safety` | Thread-safety fundamentals | lost updates, check-then-act, atomics, compute/merge, immutability | n/a | n/a | `02` | `ThreadSafetyTest` |
| 02 | `p02_transfer` | Deadlock-safe transfers | lock ordering, tryLock with backoff, deadlock detection | n/a | `01` (atomicity of compound actions) | n/a | `DeadlockSafeTransferTest` |
| 03 | `p03_async` | CompletableFuture composition | dedicated executors, timeouts, fan-out, hedging, backpressure | n/a | n/a | `04` | `CompletableFutureTest` |
| 04 | `p04_vthreads` | Virtual threads | per-task virtual threads (reflective on --release 17), pinning, bounded downstreams | n/a | `03` (executor model being replaced) | n/a | `VirtualThreadsTest` |

Module root `com.fintech.concurrency`: `ConcurrencyApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Thread-safety fundamentals** (`p01_safety`): ThreadSafetyTest green; explain happens-before.

### Stage 2: Core

- [ ] **02 Deadlock-safe transfers** (`p02_transfer`): DeadlockSafeTransferTest green; name the four Coffman conditions.
- [ ] **03 CompletableFuture composition** (`p03_async`): CompletableFutureTest green.

### Stage 3: Advanced

- [ ] **04 Virtual threads** (`p04_vthreads`): VirtualThreadsTest green on JDK 21; explain pinning.
