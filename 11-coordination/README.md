# 11 Coordination: fenced locks, leader election, ShedLock, consistent hashing, rate limiting

**Package:** `com.fintech.coordination` · **Run:** `mvn -q test -pl 11-coordination` · Redis variants: `mvn test -pl 11-coordination -Ptestcontainers`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

| Primitive | Code | Test |
|---|---|---|
| Distributed lock + fencing token | `p01_lock/LockStore`, `InMemoryLockStore`, `RedisLockStore` (Lua), `FencedStorage` | `FencedLockTest` (paused client fenced out), `RedisCoordinationTest` |
| Leader election | `p02_leader/LeaseLeaderElector` (DB lease row, heartbeat, takeover, fence) | `exactlyOneLeaderAndTakeoverAfterLeaseExpiry...` |
| ShedLock | `p03_shedlock/ShedLockConfig`, `SettlementBatchJob` | `shedLockRunsTheJobOnOnlyOneInstanceAtATime` (4 instances, 1 run) |
| Consistent hashing | `p04_hashing/ConsistentHashRing` (virtual nodes, replicas) | ~20 % of keys move when a 5th node joins |
| Rate limiting | `p05_ratelimit/TokenBucketRateLimiter`, `RedisTokenBucket` (Lua, server time) | burst + refill, shared bucket across instances |

## Locks: the uncomfortable truth

A lock with a TTL cannot guarantee mutual exclusion by itself: a client paused longer than the TTL (GC, VM migration, network partition) wakes up and acts while another client holds the lock. Two defences:
1. **Fencing tokens**: the lock service returns a monotonically increasing number; the protected resource rejects anything with a lower token than it has already seen (`FencedStorage`). This is what ZooKeeper's zxid / etcd's revision give you for free.
2. **Idempotent, conditional writes**: `UPDATE ... WHERE version = ?` or compare-and-set make the stale client's write a no-op.

Use a lock for **efficiency** (avoid duplicate work); use fencing/CAS for **correctness**. Redlock (multi-master Redis) does not fix the pause problem.

## Leader election vs ShedLock vs locks

| Need | Use |
|---|---|
| Run a cron job once across N pods | ShedLock (at-most-once per interval; skipped if the holder dies mid-run) |
| One instance continuously doing something (outbox relay, Kafka-like partition owner) | Leader election with heartbeats and a fence; followers stand by |
| Short critical section around a resource | Lock with TTL + fencing, or better: DB row lock / CAS on the resource itself |
| Kubernetes | `coordination.k8s.io/Lease` objects (same lease semantics as `LeaseLeaderElector`) |

## Rate limiting algorithms

| Algorithm | Pros | Cons |
|---|---|---|
| Token bucket (here) | Allows bursts up to capacity, smooth refill, O(1) | Needs a clock; distributed version needs atomic script |
| Leaky bucket | Perfectly smooth output | No burst tolerance |
| Fixed window counter | Trivial (`INCR` + `EXPIRE`) | 2x burst at window edges |
| Sliding window log | Exact | O(requests) memory |
| Sliding window counter | Good approximation, O(1) | Approximate |

Return `429` with `Retry-After`; rate-limit by API key/customer, not only by IP; apply at the gateway (module 13) and again in the service for defence in depth.

## Interview Q&A

**Q: Why is `SET key value NX PX ttl` necessary and why release with a script?** NX+PX makes acquire atomic (no SETNX + EXPIRE race). Release must check the owner first, otherwise a slow client deletes the lock a new owner just acquired; GET+DEL must be one Lua script to stay atomic.

**Q: ZooKeeper/etcd vs Redis for locks?** ZK/etcd are consensus-based (CP): leases survive node failure consistently and give fencing (zxid/revision) for free; Redis is AP-ish with async replication: a failover can lose a lock. Use Redis for efficiency locks and rate limits; ZK/etcd/DB for correctness.

**Q: How do you avoid the thundering herd when a leader dies?** Followers retry with jittered backoff; the DB `FOR UPDATE` serialises candidates so exactly one takes over.

**Q: Why virtual nodes?** With one point per node the ring is lumpy (one node may own 40 %). 100-200 virtual nodes per physical node even out ownership and allow weighting bigger nodes.

**Q: Where does consistent hashing show up?** Cassandra/Dynamo partitioning, Kafka consumer sticky assignment (variant), CDN/cache sharding (memcached ketama), load balancers, module 08 sharding when adding shards.
