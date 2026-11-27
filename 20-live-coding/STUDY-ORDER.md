# 20-live-coding: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.livecoding` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [07-transaction-integrity](../07-transaction-integrity/STUDY-ORDER.md), [15-concurrency](../15-concurrency/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Warm_up["Warm-up"]
    p01_lru["01 LRU cache (20 min)"]
    p02_hitcounter["02 Hit counter (15 min)"]
  end
  subgraph Core["Core"]
    p03_streams["03 Streams over transactions (25 min)"]
  end
  subgraph Advanced["Advanced"]
    p04_bank["04 Thread-safe bank transfer (30 min)"]
  end
  p01_lru -.-> p04_bank
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_lru` | LRU cache (20 min) | hash map + doubly linked list, LinkedHashMap access order | n/a | n/a | `04` | `LruCacheTest` |
| 02 | `p02_hitcounter` | Hit counter (15 min) | circular buckets, lazy reset, constant memory | n/a | n/a | n/a | `HitCounterTest` |
| 03 | `p03_streams` | Streams over transactions (25 min) | groupingBy with downstream collectors, BigDecimal reduction, toMap merge rules | n/a | n/a | n/a | `TransactionStreamsTest` |
| 04 | `p04_bank` | Thread-safe bank transfer (30 min) | validation, lock ordering, id reservation before locking, journal, conservation test | n/a | `01` (map-based design under time pressure) | n/a | `BankTest` |

Module root `com.fintech.livecoding`: `LiveCodingApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Warm-up

- [ ] **01 LRU cache (20 min)** (`p01_lru`): Rewrite LruCache from empty bodies; LruCacheTest green in 20 minutes.
- [ ] **02 Hit counter (15 min)** (`p02_hitcounter`): HitCounterTest green in 15 minutes.

### Stage 2: Core

- [ ] **03 Streams over transactions (25 min)** (`p03_streams`): TransactionStreamsTest green in 25 minutes.

### Stage 3: Advanced

- [ ] **04 Thread-safe bank transfer (30 min)** (`p04_bank`): BankTest green in 30 minutes, including oneTransferIdReusedOnDifferentAccountPairsMovesMoneyOnlyOnce.
