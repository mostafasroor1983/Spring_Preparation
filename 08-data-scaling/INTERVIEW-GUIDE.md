# 08 Data Scaling: Interview Guide

> Event sourcing, CQRS, sharding and resharding, read replicas with read-your-writes, multi-tenancy with Hibernate `@TenantId`, and caching with Caffeine (`@Cacheable(sync=true)`, TTL, write-through).
> Code: `com.fintech.scaling` · Run: `mvn -q test -pl 08-data-scaling`

---

## 1. The 60-second pitch

Scale a data tier in this order:

1. Indexes and query fixes
2. Vertical scaling
3. Caching
4. Read replicas
5. Partitioning
6. **Sharding**, as the last resort

Each step buys throughput at the cost of **consistency or complexity**:

| Pattern | Cost |
|---|---|
| Caches | Staleness |
| Replicas | Lag, which breaks read-your-writes |
| Sharding | Kills cross-shard joins and transactions |
| CQRS | Makes read models eventually consistent |

Event sourcing fits ledgers naturally: the event log *is* the audit trail, and you can rebuild any past state. All of these are runnable here, in-process, with H2 and Caffeine.

---

## 2. Core concepts in depth

### 2.1 Event sourcing (`p05_eventsourcing/`)

```
command → load aggregate (snapshot + replay events since) → check invariants → new events
        → EventStore.append(streamId, expectedVersion, events)  (PK (stream_id, version) = optimistic lock)
state   = foldLeft(initial, events, apply)
```

- **`WalletAggregate`** is a pure left fold over `WalletEvent`s (`Opened`, `Deposited`, `Withdrawn`). Invariants such as "no overdraft" are checked against the *replayed* state. On failure, nothing is stored (`invariantsAreCheckedAgainstReplayedStateAndNothingIsStoredOnFailure`).
- **Concurrency.** Two writers on the same stream both try to append version N+1. The primary key `(stream_id, version)` rejects one of them with a `ConcurrencyException` (`concurrentAppendsOnTheSameStreamConflictInsteadOfInterleaving`).
- **Snapshots every 10 events** bound the replay cost (`snapshotsBoundReplayCost`).
- **Schema evolution.** Events are immutable. Use *upcasters* to transform old event versions on read, add fields with defaults, and never change what a past event meant.
- **GDPR vs immutability.** Crypto-shredding: encrypt personal data per subject, then delete the key.

### 2.2 CQRS (`p06_cqrs/`)

```
WalletCommandHandler ──events──▶ EventStore
                         └──▶ ProjectionBus (async, single thread) ──▶ WalletBalanceProjection (read table)
WalletQueryService: balanceFromProjection()  (fast, eventually consistent)
                    balanceFromReplay()      (slow, strongly consistent)
```

`readModelIsEventuallyConsistentWhileReplayIsStronglyConsistent` shows the projection lagging, then converging.

**Projection rules:**
- Idempotent: track the last applied position or version per stream.
- Rebuildable: replay into a new table, then switch readers (blue/green).
- Monitored for lag.

**Use the strongly consistent path for decisions**, such as an overdraft check, and the projection for display.

### 2.3 Sharding (`p03_sharding/`)

- **`ShardRouter`** computes `CRC32(key) % N`. The spread is uniform (`rowsAreSpreadAcrossShardsAndPointLookupsStayLocal`).
- **`ShardedAccountStore`** keeps point lookups on one shard. Queries without the shard key **scatter-gather** to all shards.
- **`ReshardingPlanner`** shows that going from N to N+1 with hash-mod moves about (N−1)/N of the keys, roughly 80% for 4→5 (`hashModReshardingMovesMostKeys`). Fixes:
  - **Consistent hashing** (module 11) moves about 1/N of the keys.
  - **Pre-split into many logical shards** (say 1024) mapped to fewer physical nodes, and move whole logical shards.
  - **A directory or lookup service** mapping key to shard.

**Choosing a shard key for payments:** customer or account id keeps a customer's balances and history local. Never use time (all writes hit the newest shard) or random values (no locality). For lookups by payment id, embed the shard id in the id (Snowflake-style, module 19 p20), or keep a global index table.

**Hot keys.** One giant merchant overloads its shard. Split it into sub-accounts, or give it a dedicated shard.

### 2.4 Read replicas (`p02_replica/`)

```java
class ReplicaRoutingDataSource extends AbstractRoutingDataSource {
  determineCurrentLookupKey():
    if (!TransactionSynchronizationManager.isCurrentTransactionReadOnly()) return PRIMARY;
    if (ryw.mustReadFromPrimary() || !replicaHealthy) return PRIMARY;
    return REPLICA;
}
// wrapped in LazyConnectionDataSourceProxy  ← essential
```

- **Lag breaks read-your-writes.** A user pays, refreshes, and the payment is missing. `readAfterWriteFromReplicaCanBeStaleAndReadYourWritesFixesIt` simulates the lag.
- **`ReadYourWritesGuard`.** For a time window after a user's write, that user's reads go to the primary. Better alternatives:
  - Pass the primary's commit LSN (PostgreSQL) or GTID (MySQL) back to the client, and have the replica wait until it has replayed that position.
  - Session stickiness.
- **Replica down** means reads fall back to the primary (`failureInjection_replicaDownDegradesReadsToPrimary`). Make sure the primary can absorb that load.
- **Gotcha found while building.** `DataSourceTransactionManager` obtains the connection *before* it publishes the read-only flag. The router therefore always saw `readOnly=false`. `LazyConnectionDataSourceProxy` defers the physical connection to the first statement, when the flag is known.

### 2.5 Multi-tenancy (`p04_tenancy/`)

| Model | Isolation | Cost | Ops |
|---|---|---|---|
| Discriminator column (`tenant_id`), used here | Logical. Every query must filter. | Cheapest | One schema, one migration |
| Schema per tenant | Better. `search_path` per tenant. | Medium | N migrations |
| Database per tenant | Strongest, no noisy neighbours | Highest | N databases, N backups |

**Hybrid:** shared for small tenants, dedicated for large banks.

**Hibernate 6 `@TenantId`** adds `tenant_id = :current` to queries and sets it on insert.

**Gotchas found while building:**
- Boot 3.2 does **not** pick up a `CurrentTenantIdentifierResolver` bean. Register it with a `HibernatePropertiesCustomizer` (`TenancyConfig`).
- The resolver is called at bootstrap with no tenant. Return a sentinel that matches nothing, so the default is **fail-closed** (`missingTenantFailsClosed`).
- **`em.find()` by primary key is not tenant-filtered** in Hibernate 6.3. `TenantAccountRepository.findByIdForCurrentTenant` adds the guard (`tenantsNeverSeeEachOthersRows`).
- Defence in depth: PostgreSQL Row-Level Security, with `SET app.tenant_id` per transaction.

### 2.6 Caching (`p01_caching/FxRateService`)

```java
@Cacheable(cacheNames = "fx", key = "#pair", sync = true)  rate(pair)      // cache-aside + stampede protection
@CachePut(cacheNames = "fx", key = "#pair")                update(pair, r) // write-through
@CacheEvict(cacheNames = "fx", key = "#pair")              evict(pair)
// Caffeine: expireAfterWrite, maximumSize, recordStats
```

- **Cache-aside** is shown by `cacheAsideHitsMissesTtlAndWriteThrough`, which covers hits, misses, TTL expiry and write-through.
- **`sync = true`** collapses concurrent misses for the same key into **one** load. Without it, 100 threads cause 100 calls to the FX provider (`syncTrueCollapsesConcurrentMissesIntoOneLoad`).
- **Exceptions are not cached,** so a failed load retries next time.
- **What to cache:** reference data that tolerates staleness (FX *display* rates with a TTL, configuration, BIN tables). **Never** cache balances or anything a money decision depends on without version checks.
- **Local vs distributed.** Caffeine is nanoseconds away and per-instance. Redis is shared and costs a network hop. A common setup is two-level: Caffeine in front of Redis, with short local TTLs or pub/sub invalidation.
- **Strategies:**

| Strategy | Behaviour |
|---|---|
| Cache-aside | The app loads on a miss and invalidates on write |
| Read-through | The cache loads for you |
| Write-through | Synchronous write to the cache and the DB |
| Write-behind | Asynchronous DB write. Risky for money. |
| Refresh-ahead | Reload before expiry |

---

## 3. Code map

| Area | Classes | Tests |
|---|---|---|
| Event sourcing | `WalletAggregate`, `WalletEvent`, `EventStore`, `WalletRepository`, `ConcurrencyException` | `CqrsAndEventSourcingTest` |
| CQRS | `WalletCommandHandler`, `ProjectionBus`, `WalletBalanceProjection`, `WalletQueryService` | `CqrsAndEventSourcingTest` |
| Sharding | `ShardRouter`, `ShardedAccountStore`, `ReshardingPlanner` | `ShardingAndReplicaTest` |
| Replicas | `ReplicaRoutingDataSource`, `ReplicatedBalanceStore`, `ReadYourWritesGuard` | `ShardingAndReplicaTest` |
| Tenancy | `TenantAccount`, `TenantContext`, `TenantIdentifierResolver`, `TenancyConfig`, `TenantAccountRepository` | `MultiTenancyAndCachingTest` |
| Caching | `FxRateService` | `MultiTenancyAndCachingTest` |

---

## 4. Pitfalls

1. **Event-sourcing CRUD data.** All of the complexity, none of the benefit.
2. **Projections that are not idempotent.** Replays and redeliveries double-count.
3. **Reading the projection to validate a command.** Stale state lets an overdraft through.
4. **Sharding too early.** Cross-shard reports, transactions and migrations become expensive forever.
5. **Hash-mod sharding without a resharding plan.**
6. **Replicas in money flows.** Reading a stale balance before a debit.
7. **A tenant resolver that defaults to "all tenants"** or a default tenant when the context is missing. Fail closed.
8. **Caching mutable decision data.** Missing invalidation on other instances, unbounded caches, and caching `null` or errors.

---

## 5. Interview Q&A

### Fundamentals

**Q1. CQRS vs event sourcing?**
CQRS separates the write model (commands) from read models (queries). Event sourcing stores state as an append-only sequence of events. Each can exist alone. ES almost always comes with CQRS, because querying raw events is impractical.

**Q2. What is a projection?**
A read model built by consuming events: a table, a search index or a cache, shaped for one query. It is disposable and can be rebuilt by replaying events.

**Q3. Replication lag: what is it, and what does it break?**
The delay before the primary's writes appear on a replica. It breaks read-your-writes (I don't see my payment) and monotonic reads (data appears, then disappears, when I hit different replicas).

**Q4. Partitioning vs sharding?**
Partitioning splits a table inside one database (PostgreSQL declarative partitioning by range or hash). Sharding splits data across **separate database servers**, which needs routing in the application or a proxy.

**Q5. What does `@Cacheable(sync = true)` do?**
For concurrent misses on the same key, only one thread calls the method, and the others wait for its result. This prevents cache stampedes on expensive loaders. It supports a single cache name only.

### Intermediate

**Q6. How do you handle concurrency in an event store?**
Append with an expected version. The store accepts the append only if the stream's current version equals the expected one, enforced by a unique key `(stream_id, version)`. The loser reloads and retries the command.

**Q7. How do you rebuild a projection without downtime?**
1. Create the new projection table.
2. Replay from position 0 while the old projection keeps serving.
3. Catch up to live.
4. Switch reads (feature flag or view swap).
5. Drop the old table.

Projections record their checkpoint position.

**Q8. Consistent hashing vs hash-mod?**
Hash-mod remaps most keys when N changes. Consistent hashing places nodes and keys on a ring, so adding a node moves only the keys between it and its predecessor, about 1/N. Virtual nodes smooth the distribution (module 11).

**Q9. How do you implement read-your-writes with replicas?**
- Route to the primary for a short window after a user's write (this module).
- Or return the commit LSN/GTID and make the replica wait until it has replayed that position.
- Or pin the session to the primary.
- Or read from a cache updated on write.

**Q10. Which multi-tenancy model for a B2B payments SaaS?**
Start with a discriminator column plus RLS for small tenants. Offer schema or database per tenant for large, regulated tenants that need data residency, dedicated encryption keys or noisy-neighbour isolation. Route by tenant in a directory.

**Q11. Spring Cache vs Hibernate second-level cache?**
Spring Cache caches method results in any store (Caffeine, Redis). The Hibernate L2 cache caches entities by id and is invalidated only by writes through Hibernate, so it breaks with external writers. Prefer Spring Cache for reference data and avoid L2 for money entities.

### Senior

**Q12. Design the data layer for a wallet app with 50M users.**
- **Writes:** sharded by user id, with an append-only ledger (event-sourced or postings) per shard.
- **Reads:** replicas for history, with read-your-writes after a write for the user's own history.
- **CQRS projections** for search and statements.
- **Caching** for FX and config only.
- **Global ids** that embed the shard.
- **Cross-shard transfers** run as a saga, with a pending state on each side (module 10).
- **Analytics** through CDC to a warehouse.
- **Hot merchants** get dedicated shards or sub-accounts.

**Q13. A cross-shard transfer between users on different shards: how?**
There is no single ACID transaction. Run a saga:
1. Debit the source (reserve) on shard A, and write to the outbox.
2. Credit the destination on shard B through an idempotent consumer.
3. On failure, compensate on shard A.

Alternatively, route both legs through a clearing account so each shard's transaction balances locally.

**Q14. How do you evolve event schemas?**
- Version events (`WalletDepositedV2`).
- Upcast old versions on read into the newest shape.
- Make only additive changes with defaults.
- Never repurpose fields.
- For breaking changes, write a new event type and migrate projections.
- Keep a schema registry if events cross service boundaries (Avro or Protobuf, compatibility checks).

**Q15. How do you keep Caffeine caches consistent across 20 instances?**
- Short TTLs, if that is acceptable.
- Pub/sub invalidation (Redis or Kafka topic) on writes.
- Versioned keys, for example including the config version.
- Or move to a shared Redis with a small local near-cache.

Accept bounded staleness explicitly, and document it per cache.

### Scenario

**Q16. After launch, one shard's CPU sits at 95% while the others are at 20%.**
- Find the hot key: top keys by QPS (one large merchant, or a test account in a loop).
- If one key is hot, split it into sub-accounts or move it to a dedicated shard.
- If the routing is skewed (a bad hash or sequential ids under range sharding), pre-split into more logical shards, rebalance, and use consistent hashing.

**Q17. Users see a payment, refresh, and it disappears.**
That is a monotonic-reads violation: the load balancer sent requests to replicas with different lag. Fix it with sticky replica selection per session, read-your-writes routing, or reads from the primary for recent activity. Monitor lag.

**Q18. A customer of tenant A reports seeing tenant B's account.**
1. This is a severity-1 incident.
2. Check paths that bypass the tenant filter: `em.find` (the gotcha here), native queries, caches keyed without the tenant, async threads that lost `TenantContext`, and batch jobs.
3. Fix it with fail-closed resolution, the tenant in every cache key, and RLS as a backstop.
4. Add regression tests, and complete breach notification as required.

---

## 6. Hands-on drills

1. Replace `ShardRouter` with the module 11 `ConsistentHashRing` and assert that about 20% of keys move when going from 4 to 5 shards.
2. Add an upcaster for a `DepositedV1` event that lacked `currency`.
3. Make `ReadYourWritesGuard` LSN-based: store a "position" on write, and make the replica wait.
4. Add a tenant id to the `FxRateService` cache key and explain why it is needed for per-tenant pricing.
