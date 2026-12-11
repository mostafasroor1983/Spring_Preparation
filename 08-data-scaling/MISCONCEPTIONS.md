# 08 Data Scaling: Misconceptions and Advanced Topics

> Caching, replicas, sharding, multi-tenancy, event sourcing and CQRS: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "A cache in front of the database can only make things faster."

**Why it fails.** It also brings two new problems:
- **Stale data.** Decisions are made on old values.
- **The stampede.** When a hot key expires, *every* concurrent request misses at once and hammers the slow loader (an FX provider) at the same moment.

```java
@Cacheable("fx") BigDecimal rate(String pair)                 // Wrong: 100 concurrent misses mean 100 provider calls
@Cacheable(cacheNames = "fx", sync = true) BigDecimal rate(String pair)   // Right: one load, the others wait for it
```

**Rule.** Cache only data that tolerates staleness, with a TTL. Use `sync = true` for expensive loaders. Never cache balances or anything you authorise money against.

**Proven by:** `MultiTenancyAndCachingTest.syncTrueCollapsesConcurrentMissesIntoOneLoad`, `MultiTenancyAndCachingTest.cacheAsideHitsMissesTtlAndWriteThrough`

### M2. "Read replicas are the same database, just more of it."

**Why it fails.** Replication is asynchronous, so a replica lags. A user pays, refreshes, and the payment is missing (read-your-writes is broken). Two consecutive reads served by different replicas can go backwards in time.

```java
@Transactional(readOnly = true) List<Payment> history(...)   // Wrong: always a replica, even right after a write

// Right: route to the primary for this user for a window after their write (or wait for the replica's LSN)
if (ryw.mustReadFromPrimary()) return PRIMARY;
```

**Rule.** Use replicas for reports and other users' data. After a user's own write, read their data from the primary, or wait for the replica to catch up.

**Proven by:** `ShardingAndReplicaTest.readAfterWriteFromReplicaCanBeStaleAndReadYourWritesFixesIt`, `ShardingAndReplicaTest.failureInjection_replicaDownDegradesReadsToPrimary`

### M3. "`@Transactional(readOnly = true)` is enough to route to the replica."

**Why it fails.** `DataSourceTransactionManager` fetches the connection **before** it publishes the read-only flag. A routing `DataSource` therefore always sees "read-write" and picks the primary, so the replica is never used and nobody notices.

```java
new ReplicaRoutingDataSource(...)                                      // Wrong: decides too early
new LazyConnectionDataSourceProxy(new ReplicaRoutingDataSource(...))   // Right: picks at the first statement
```

**Rule.** Wrap a routing data source in `LazyConnectionDataSourceProxy`, and prove which data source served the read.

**Proven by:** `ShardingAndReplicaTest.readAfterWriteFromReplicaCanBeStaleAndReadYourWritesFixesIt`

### M4. "Adding a shard is like adding a server: data spreads out a bit."

**Why it fails.** With `hash(key) % N`, changing N remaps almost **every** key: going from 4 to 5 shards moves about 80% of the data. That's a full migration, not "a bit".

```java
shard = crc32(key) % shards;                 // Wrong for growth: N→N+1 moves ~(N-1)/N of keys
ring.ownerOf(key)                            // Right: consistent hashing moves ~1/N (module 11)
// or: 1024 logical shards mapped to a few physical nodes; move whole logical shards
```

**Rule.** Choose a scheme that makes resharding cheap before you need it. Pick the shard key so that transactions stay on one shard.

**Proven by:** `ShardingAndReplicaTest.hashModReshardingMovesMostKeys`, `ShardingAndReplicaTest.rowsAreSpreadAcrossShardsAndPointLookupsStayLocal`

### M5. "Hibernate `@TenantId` filters every access, so tenants are isolated."

**Why it fails.** In Hibernate 6.3 (this stack), `@TenantId` filters **queries**, but `em.find(id)` loads by primary key **without** the tenant filter. Tenant A can read tenant B's row by guessing an id. Newer Hibernate (6.6) closes this gap, but a version bump should not be your only defence. A resolver that falls back to a default tenant is also a breach.

```java
accounts.findById(id)                                   // Wrong (6.3): not tenant-filtered
accounts.findByIdForCurrentTenant(id)                   // Right: explicit guard
resolveCurrentTenantIdentifier() → NO_TENANT sentinel   // and fail closed when no tenant is set
```

**Rule.** Guard primary-key loads, fail closed, and add database-level row security as a backstop.

**Proven by:** `MultiTenancyAndCachingTest.tenantsNeverSeeEachOthersRows`, `MultiTenancyAndCachingTest.missingTenantFailsClosed`

### M6. "With CQRS I can validate commands against the read model."

**Why it fails.** The read model is **eventually** consistent. Validating an overdraft against a projection that is 200 ms behind lets two quick withdrawals both pass.

```java
if (projection.balance(w) >= amount) withdraw();         // Wrong: stale
WalletAggregate w = repo.load(id);                        // Right: replay events, decide on current state,
w.withdraw(amount);                                       // append with expected version (conflict = retry)
```

**Rule.** Make decisions on the write model (strongly consistent). The read model is for display.

**Proven by:** `CqrsAndEventSourcingTest.readModelIsEventuallyConsistentWhileReplayIsStronglyConsistent`, `CqrsAndEventSourcingTest.invariantsAreCheckedAgainstReplayedStateAndNothingIsStoredOnFailure`

### M7. "Event sourcing needs locks to stop concurrent writers."

**Why it fails.** It doesn't need locks; it needs an **expected version**. Each append says "I read up to version N, store N+1". A unique key on `(stream_id, version)` lets exactly one of two concurrent appenders win. The loser reloads and retries the command.

**Rule.** Use optimistic concurrency per stream, and use snapshots to bound replay cost.

**Proven by:** `CqrsAndEventSourcingTest.concurrentAppendsOnTheSameStreamConflictInsteadOfInterleaving`, `CqrsAndEventSourcingTest.snapshotsBoundReplayCost`

---

## Advanced topics made clear

### A1. The scaling ladder, with the cost of each rung

| Rung | Buys | Costs |
|---|---|---|
| Indexes and query fixes | Often 10-100x | Nothing but effort |
| Cache | Read latency and load | Staleness, invalidation |
| Read replicas | Read throughput | Lag, broken read-your-writes |
| Partitioning (one DB) | Manageable big tables | Partition-key discipline |
| Sharding | Write throughput | Cross-shard queries and transactions, resharding |
| CQRS / event sourcing | Independent read/write shapes, full history | Eventual read models, schema evolution |

Climb only as far as you must. Each rung is a permanent tax.

### A2. Event sourcing in five lines

```java
state = events.stream().reduce(initial, Aggregate::apply, ...);   // current state is a left fold
newEvents = state.decide(command);                                // invariants are checked on folded state
store.append(streamId, expectedVersion, newEvents);               // optimistic concurrency
bus.publish(newEvents);                                           // projections update asynchronously
```

**Proven by:** `CqrsAndEventSourcingTest.eventsArePersistedAndReplayRebuildsState`

### A3. Read-your-writes options, from simplest to strongest

1. Route the writer to the primary for a short window (this module).
2. Use sticky sessions to one replica, which gives monotonic reads.
3. Return the primary's commit position (LSN/GTID) and make the replica wait until it has replayed it, which gives exact read-your-writes.

---

## Takeaway

1. Caches need TTLs, `sync=true` for hot loaders, and nothing money-deciding inside.
2. Replicas lag. Read your own writes from the primary, and use `LazyConnectionDataSourceProxy` for routing.
3. Plan resharding before sharding. Choose a shard key that keeps transactions local.
4. Guard every tenant access path and fail closed.
5. Decide on the write model. Projections are for reading.
