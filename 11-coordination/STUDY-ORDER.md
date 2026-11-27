# 11-coordination: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.coordination` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [06-db-deep-dive](../06-db-deep-dive/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_lock["01 Distributed locks and fencing tokens"]
  end
  subgraph Core["Core"]
    p02_leader["02 Lease-based leader election"]
    p03_shedlock["03 Cluster-wide scheduled jobs (ShedLock)"]
  end
  subgraph Advanced["Advanced"]
    p04_hashing["04 Consistent hashing"]
    p05_ratelimit["05 Token-bucket rate limiting"]
  end
  p01_lock -.-> p02_leader
  p01_lock -.-> p03_shedlock
  p02_leader -.-> p03_shedlock
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_lock` | Distributed locks and fencing tokens | TTL locks, owner-only release, monotonic fencing tokens, Redis Lua | n/a | n/a | `02`, `03` | `FencedLockTest`, `RedisCoordinationTest` |
| 02 | `p02_leader` | Lease-based leader election | lease row, heartbeat, takeover with a higher fence, resign without resetting the fence | n/a | `01` (a lease is a renewable lock and needs the same fencing) | `03` | `LeaderElectionAndShedLockTest` |
| 03 | `p03_shedlock` | Cluster-wide scheduled jobs (ShedLock) | @SchedulerLock, lockAtMostFor/lockAtLeastFor, at-most-once per trigger | n/a | `01` (a lock row with TTL); `02` (when to prefer a leader instead) | n/a | `LeaderElectionAndShedLockTest` |
| 04 | `p04_hashing` | Consistent hashing | ring, virtual nodes, replicas, key movement | n/a | n/a | n/a | `HashingAndRateLimitTest` |
| 05 | `p05_ratelimit` | Token-bucket rate limiting | burst + refill, Redis Lua with server time | n/a | n/a | n/a | `HashingAndRateLimitTest`, `RedisCoordinationTest` |

Module root `com.fintech.coordination`: `CoordinationApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Distributed locks and fencing tokens** (`p01_lock`): FencedLockTest green; explain why a TTL lock alone cannot guarantee exclusion.

### Stage 2: Core

- [ ] **02 Lease-based leader election** (`p02_leader`): exactlyOneLeaderAndTakeoverAfterLeaseExpiryWithHigherFence green.
- [ ] **03 Cluster-wide scheduled jobs (ShedLock)** (`p03_shedlock`): shedLockRunsTheJobOnOnlyOneInstanceAtATime green.

### Stage 3: Advanced

- [ ] **04 Consistent hashing** (`p04_hashing`): consistentHashingSpreadsKeysAndMovesOnlyAFractionWhenANodeJoins green.
- [ ] **05 Token-bucket rate limiting** (`p05_ratelimit`): tokenBucketAllowsBurstThenRefillsAtSteadyRate green; compare token bucket with sliding windows.
