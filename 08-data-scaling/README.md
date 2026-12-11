# 08 Data scaling: CQRS, event sourcing, sharding, read replicas, multi-tenancy, caching

**Package:** `com.fintech.scaling` · **Run:** `mvn -q test -pl 08-data-scaling`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

Everything runs in-process (H2 databases created on the fly, Caffeine, a single-thread projection bus) so each
pattern's *behaviour* is testable without infrastructure.

| Pattern | Code | Test shows |
|---|---|---|
| Event sourcing | `p05_eventsourcing/*`: `WalletAggregate` (left fold), `EventStore` (PK = optimistic lock), snapshots every 10 | replay rebuilds state, invariants vs replayed state, concurrent appends conflict, snapshot bounds replay cost |
| CQRS | `p06_cqrs/*`: command handler -> events -> async `ProjectionBus` -> `WalletBalanceProjection`; two read paths | projection lags then converges; replay read is always right |
| Sharding | `p03_sharding/*`: hash-mod router over N H2 DBs, scatter-gather, resharding cost | uniform spread, lookups need the shard key, adding a shard moves ~80% of keys |
| Read replicas | `p02_replica/*`: `AbstractRoutingDataSource` keyed on `readOnly`, simulated lag, read-your-writes guard, health fallback | stale read after write, RYW fixes it, replica-down degrades to primary |
| Multi-tenancy | `p04_tenancy/*`: Hibernate `@TenantId` + `CurrentTenantIdentifierResolver` | tenant isolation even by primary key, fail-closed without tenant |
| Caching | `p01_caching/FxRateService`: `@Cacheable(sync=true)`, `@CachePut`, `@CacheEvict`, Caffeine TTL + stats | hits/misses/TTL, write-through, exceptions not cached, stampede collapse |

## Decision guide

**CQRS / event sourcing**: use when you need audit/replay/temporal queries (ledgers!), different read and write shapes, or very high write throughput. Costs: eventual consistency of read models, event schema evolution (upcasters), snapshotting, harder ad-hoc queries, "what is the current state?" is a projection question. Do not event-source CRUD reference data.

**Sharding**: last resort after vertical scaling, read replicas, caching, and partitioning. Pick a shard key that keeps transactions local (customer/tenant id), prepare for scatter-gather and no cross-shard joins/transactions, and use consistent hashing or directory-based routing to make resharding cheap. Hot keys (one huge merchant) need special handling.

**Read replicas**: offload reads; replication lag breaks read-your-writes and monotonic reads. Mitigations: route to primary for a window after a write (here), pass the primary's LSN/GTID and wait on the replica, or pin sessions. Replica for reports, primary for anything in a money flow.

**Multi-tenancy**: discriminator column (cheapest, strongest need for query filtering: `@TenantId` does it for you), schema-per-tenant (isolation, migrations x N), database-per-tenant (noisy-neighbour isolation, cost). Mix: shared for small tenants, dedicated for the big banks.

**Caching**: cache-aside for read-heavy, tolerant-to-staleness data (FX reference rates with TTL, config, product catalog). Never cache balances or anything you make decisions on without a version check. Invalidate on write (`@CacheEvict`/`@CachePut`), use `sync=true` for expensive loaders, keep TTLs short, and expose hit ratio metrics. Distributed cache (Redis) when many instances must share; local Caffeine in front for latency.

## Interview Q&A

**Q: How do you guarantee ordering in an event-sourced aggregate?** The stream version is a per-aggregate sequence; appends are conditional on the expected version (PK conflict here, `expectedVersion` in EventStoreDB/Axon). Cross-aggregate ordering is not guaranteed and should not be relied upon.

**Q: How do you rebuild a projection?** Replay all events from the start into a fresh table, then switch readers (blue/green projections). Projections must be idempotent (track last applied position).

**Q: What is the difference between CQRS and event sourcing?** CQRS splits read/write models; event sourcing stores state as events. Each works without the other, but ES almost always implies CQRS because querying events directly is impractical.

**Q: How would you pick a shard key for payments?** Account or customer id (locality for balances), never time (hot shard) or random (no locality). Secondary lookups (by payment id) go through a global index table or carry the shard id inside the id.

**Q: Hibernate second-level cache vs Spring Cache?** L2 caches entities by id inside Hibernate (needs a provider, invalidation on writes through Hibernate only); Spring Cache caches method results (any shape, any store). For FX/config, Spring Cache; for entity-by-id reads in a monolith, L2 with care.

**Q: How do you detect replication lag?** `pg_stat_replication` / `pg_last_wal_replay_lsn()` on the replica, exported as a gauge; alert and route reads to primary when lag exceeds the SLO.

## Gotchas found while writing the tests (keep these for interviews)

- **Routing datasource + `readOnly`**: `DataSourceTransactionManager.doBegin` obtains the connection *before* the read-only flag is published to `TransactionSynchronizationManager`, so `AbstractRoutingDataSource` always saw `readOnly=false`. Wrap the router in `LazyConnectionDataSourceProxy` so the physical connection is fetched at the first statement. (`ReplicatedBalanceStore`)
- **`@TenantId` and `em.find()`**: Hibernate 6.3 filters tenant on queries but not on primary-key loads; `TenantAccountRepository.findByIdForCurrentTenant` adds the guard.
- **Boot does not register `CurrentTenantIdentifierResolver` beans**: use a `HibernatePropertiesCustomizer` (`TenancyConfig`). The resolver must also tolerate bootstrap-time sessions with no tenant bound (sentinel tenant, fail-closed).
