# 07. Account-level concurrency control (locking at scale)

<!-- capacity: daily=100000000 peakFactor=5 recordBytes=200 years=1 replication=3 latency=0.005 -->

![Account-level concurrency control (locking at scale)](../diagrams/07-distributed-locking.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- Serialise conflicting operations on the same account (withdrawals, card holds, transfers) across hundreds of service instances.
- No double spend even under retries, GC pauses and network partitions; no global lock bottleneck.
- NFR: lock acquisition p99 < 5 ms, uncontended operations unaffected, automatic recovery from crashed holders.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 100,000,000 | given |
| Average TPS | 1,157 | daily / 86,400 |
| Peak TPS | 5,788 | average x 5 (peak factor) |
| Record size | 200 bytes | row + indexes + event copy |
| Peak write bandwidth | 1.2 MB/s | peak TPS x record size |
| Storage | 21.9 TB | daily x size x 365 x 1 years x 3 replicas |
| In-flight requests at peak | 29 | Little's law: peak TPS x 0.005 s latency |

## S - Storage schema

- Option A: DB row locks / optimistic versions on the account row (preferred when the account lives in one DB)
- Option B: lease table / etcd / Redis keys `lock:{account}` with owner + TTL + **fencing token**
- Resource side: `accounts.last_fence` column; writes conditional on `fence > last_fence`

## H - High-level design

Prefer **single-writer partitioning**: route all commands for an account to one partition (Kafka key = account id) consumed by one instance at a time - no locks at all, ordered processing. Where synchronous APIs need exclusivity, use DB row locks in id order or optimistic versions. A distributed lock service is a last resort and always paired with fencing tokens checked by the datastore.

## A - APIs

- Internal: `acquire(account, ttl) -> fence`, `renew`, `release` (owner-checked)
- Command bus: `account.commands` topic keyed by account id
- Datastore contract: `UPDATE accounts SET ..., last_fence = :fence WHERE id = :id AND last_fence < :fence`

## D - Detailed design

- **Why fencing**: a holder paused beyond its TTL wakes up believing it owns the lock; only the resource can reject its stale writes (module 11).
- **Lock ordering** for multi-account operations prevents deadlocks; `NOWAIT`/`SKIP LOCKED` for queue-like workloads (module 06).
- **Hot accounts**: lock contention on a few accounts (exchange omnibus, fee accounts) -> sub-account striping or batching (design 04).
- **Partition rebalancing**: during a Kafka rebalance two consumers may briefly process the same key; idempotent handlers + fencing via generation id/epoch make it safe.
- **Leases over locks** for leaders (relay, schedulers): heartbeat + monotonic epoch (module 11 LeaseLeaderElector).

## E - Evaluation

- Single-writer partitioning scales linearly with partitions and removes lock latency, at the cost of async APIs.
- DB locks are simplest and correct when data lives in one database; contention is visible in `pg_locks`.
- Redis locks are efficiency locks (avoid duplicate work), not correctness guarantees, unless fenced.
- Failure: crashed holder -> TTL expiry; partitioned holder -> fenced out.

## D - Distinctive component

The decision ladder **partition > database lock > fenced distributed lock**: most 'distributed locking' problems disappear when ownership of the data is partitioned.
