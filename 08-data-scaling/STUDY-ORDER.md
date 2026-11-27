# 08-data-scaling: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.scaling` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [05-jpa-ledger](../05-jpa-ledger/STUDY-ORDER.md), [07-transaction-integrity](../07-transaction-integrity/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Read_scaling["Read scaling"]
    p01_caching["01 Caching with Caffeine"]
    p02_replica["02 Read replicas and read-your-writes"]
  end
  subgraph Write_scaling["Write scaling"]
    p03_sharding["03 Sharding and resharding cost"]
    p04_tenancy["04 Multi-tenancy with @TenantId"]
  end
  subgraph Advanced["Advanced"]
    p05_eventsourcing["05 Event sourcing"]
    p06_cqrs["06 CQRS read models"]
  end
  p05_eventsourcing --> p06_cqrs
  p01_caching -.-> p02_replica
  p02_replica -.-> p03_sharding
  p03_sharding -.-> p04_tenancy
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_caching` | Caching with Caffeine | cache-aside, write-through, TTL, sync=true stampede protection | n/a | n/a | `02` | `MultiTenancyAndCachingTest` |
| 02 | `p02_replica` | Read replicas and read-your-writes | AbstractRoutingDataSource, LazyConnectionDataSourceProxy, replica lag, RYW guard | n/a | `01` (next rung of the read-scaling ladder after caching) | `03` | `ShardingAndReplicaTest` |
| 03 | `p03_sharding` | Sharding and resharding cost | hash-mod routing, scatter-gather, keys moved on resharding | n/a | `02` (what to try before sharding) | `04` | `ShardingAndReplicaTest` |
| 04 | `p04_tenancy` | Multi-tenancy with @TenantId | discriminator tenancy, fail-closed resolver, em.find() gap | n/a | `03` (tenant id as a partition key) | n/a | `MultiTenancyAndCachingTest` |
| 05 | `p05_eventsourcing` | Event sourcing | left fold over events, expected-version append, snapshots | n/a | n/a | `06` | `CqrsAndEventSourcingTest` |
| 06 | `p06_cqrs` | CQRS read models | async projections, eventual vs strong read paths | `05` | n/a | n/a | `CqrsAndEventSourcingTest` |

Module root `com.fintech.scaling`: `ClockConfig`, `ScalingApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Read scaling

- [ ] **01 Caching with Caffeine** (`p01_caching`): cacheAsideHitsMissesTtlAndWriteThrough and syncTrueCollapsesConcurrentMissesIntoOneLoad green.
- [ ] **02 Read replicas and read-your-writes** (`p02_replica`): readAfterWriteFromReplicaCanBeStaleAndReadYourWritesFixesIt green.

### Stage 2: Write scaling

- [ ] **03 Sharding and resharding cost** (`p03_sharding`): hashModReshardingMovesMostKeys green; pick a shard key for payments.
- [ ] **04 Multi-tenancy with @TenantId** (`p04_tenancy`): tenantsNeverSeeEachOthersRows and missingTenantFailsClosed green.

### Stage 3: Advanced

- [ ] **05 Event sourcing** (`p05_eventsourcing`): CqrsAndEventSourcingTest event-store tests green.
- [ ] **06 CQRS read models** (`p06_cqrs`): readModelIsEventuallyConsistentWhileReplayIsStronglyConsistent green.
