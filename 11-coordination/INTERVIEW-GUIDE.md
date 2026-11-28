# 11 Distributed Coordination: Interview Guide

> Distributed locks and their limits, fencing tokens, Redis Lua scripts, lease-based leader election, ShedLock for scheduled jobs, consistent hashing with virtual nodes, and token-bucket rate limiting (local and Redis).
> Code: `com.fintech.coordination` · Run: `mvn -q test -pl 11-coordination` · Redis tests: `mvn test -Ptestcontainers -pl 11-coordination`

---

## 1. The 60-second pitch

Coordinating N instances needs a few primitives:

| Primitive | Purpose |
|---|---|
| Locks | Mutual exclusion |
| Leader election | One active worker |
| ShedLock | A cron job that runs once across the cluster |
| Consistent hashing | Stable key ownership |
| Rate limiting | Fairness and protection |

**The uncomfortable truth:** a TTL lock **cannot** guarantee mutual exclusion on its own. A process paused by GC past the TTL wakes up and acts anyway. Correctness needs **fencing tokens**, or conditional writes on the protected resource. Use locks for *efficiency*, and fencing or CAS for *correctness*.

---

## 2. Core concepts in depth

### 2.1 Locks and fencing (`p01_lock/`)

```
Client A: acquire → token 33 ...... GC pause 40 s (TTL 30 s expires) ...... write(token 33) ✗ rejected
Client B:                       acquire → token 34 → write(token 34) ✓  (storage now remembers 34)
```

- **`LockStore`** has two implementations:
  - `InMemoryLockStore` uses an injected `Clock`, so tests advance time instead of sleeping.
  - `RedisLockStore` is atomic through Lua.
- Each acquire returns a **monotonically increasing token** (`tokensAreMonotonicAcrossAcquisitions`).
- **`FencedStorage`** remembers the highest token it has seen and rejects lower ones (`failureInjection_pausedClientWithExpiredLockIsFencedOut`).
- **Owner-only release and renew** (`mutualExclusionAndOwnerOnlyRelease`, `renewExtendsOnlyWhileHeld`). A slow client must not delete a lock that a new owner now holds.

**Redis implementation:**

```lua
-- acquire: SET lock:{name} owner NX PX ttl ; INCR fence:{name} → token
-- release (atomic check-and-delete):
if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) else return 0 end
```

`SET NX PX` is atomic. The old `SETNX` + `EXPIRE` pair could leave a lock with no TTL if the process crashed in between.

**Redlock** (acquire on a majority of independent Redis masters) does **not** solve the pause problem. It also depends on bounded clock drift, which is Kleppmann's critique. For correctness, use consensus systems (ZooKeeper zxid, etcd revision) that provide fencing tokens natively, or a DB row with a version.

### 2.2 Lease-based leader election (`p02_leader/LeaseLeaderElector`)

```sql
leader_lease(name PK, holder, expires_at, fence)

tryAcquireOrRenew(me):
  SELECT ... FOR UPDATE                                    -- serialise candidates
  if row.holder == me            → expires_at = now + ttl  (renew, same fence)
  else if row.expires_at < now   → holder = me, fence = fence + 1, expires_at = now + ttl  (takeover)
  else                           → not leader
resign(me): UPDATE SET expires_at = EPOCH WHERE holder = me   -- expire, never delete
```

- Exactly one leader at a time. After the lease expires, a follower takes over **with a higher fence** (`exactlyOneLeaderAndTakeoverAfterLeaseExpiryWithHigherFence`).
- **Bug fixed in this repo:** `resign()` used to **delete** the row, so the next leader restarted the fence at 1. A stale ex-leader holding fence 2 could then outrank the new leader. Resign now *expires* the lease, so the fence stays monotonic.
- The leader heartbeats (renews) at about TTL/3. If a renew fails, it must **stop acting immediately**. Use the fence on every side effect.
- **Kubernetes equivalent:** `coordination.k8s.io/v1 Lease` objects (`holderIdentity`, `leaseDurationSeconds`, `renewTime`), used by controllers and by Spring Cloud Kubernetes leader election.

### 2.3 ShedLock (`p03_shedlock/`)

```java
@Scheduled(cron = "0 0 2 * * *")
@SchedulerLock(name = "settlementBatch", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
public void run() { ... }
```

- A lock row in a `shedlock` table, through the JDBC provider. A run happens only if the row is free or expired.
- `shedLockRunsTheJobOnOnlyOneInstanceAtATime`: 4 instances fire, 1 runs.
- **`lockAtMostFor`** is a safety net in case the holder dies. Set it well above the normal run time.
- **`lockAtLeastFor`** stops fast instances re-running the job because of clock skew between nodes.
- **Semantics:** at most once per trigger. If the holder dies mid-run, that run is simply lost, so jobs must be **idempotent and restartable**, for example by processing unsettled rows rather than "today's" rows.
- **ShedLock vs leader election:** ShedLock suits periodic jobs. Leader election suits a continuously running singleton such as an outbox relay.

### 2.4 Consistent hashing (`p04_hashing/ConsistentHashRing`)

```
ring: sorted map hash → node, each node placed at V virtual points (e.g. 160)
owner(key)    = first node clockwise from hash(key)          (ceilingEntry, wrap around)
replicas(key) = next R distinct nodes clockwise
```

- Adding a 5th node moves about **1/5 (≈20%)** of keys, versus about 80% with hash-mod (module 08). See `consistentHashingSpreadsKeysAndMovesOnlyAFractionWhenANodeJoins`.
- **Virtual nodes** even out ownership. Without them, one node can own 40% of the ring. They also allow weighting, by giving a larger node more vnodes.
- **Used in** Cassandra and DynamoDB partitioning, memcached clients (ketama), Envoy's ring-hash load balancer, and sticky routing.
- **Alternatives:** rendezvous (HRW) hashing, which needs no ring and has simple weighting, and jump consistent hash.

### 2.5 Rate limiting (`p05_ratelimit/`)

**Token bucket:**

```
capacity C, refill rate r tokens/s
on request: tokens = min(C, tokens + (now - last) * r); last = now
            if tokens >= 1: tokens -= 1; allow  else: deny (429, Retry-After = (1 - tokens) / r)
```

- `tokenBucketAllowsBurstThenRefillsAtSteadyRate` uses a fake clock: a burst up to C, then a steady rate r.
- **`RedisTokenBucket`** runs the same algorithm in a Lua script, using **Redis server time** (`redis.call('TIME')`) so client clock skew does not matter. Its state is shared across instances (`redisTokenBucketIsSharedAcrossInstances`).

| Algorithm | Burst | Memory | Accuracy |
|---|---|---|---|
| Token bucket | Up to C | O(1) | Good |
| Leaky bucket (queue) | None. The output is smooth. | O(queue) | Good |
| Fixed window (`INCR` + `EXPIRE`) | 2× at window edges | O(1) | Poor at edges |
| Sliding window log | Exact | O(N requests) | Exact |
| Sliding window counter | Weighted previous + current window | O(1) | Approximate |

**Where to apply it:** at the gateway (per API key or client), plus in the service as defence in depth. Respond with **429 + `Retry-After`**. For partners, expose `RateLimit-Limit/Remaining/Reset` headers.

---

## 3. Code map

| Class | Concept | Test |
|---|---|---|
| `p01_lock/LockStore`, `InMemoryLockStore`, `RedisLockStore`, `LockConfig` | TTL lock + fence, owner-only release | `FencedLockTest`, `RedisCoordinationTest` |
| `p01_lock/FencedStorage` | Rejects stale tokens | `failureInjection_pausedClient...` |
| `p02_leader/LeaseLeaderElector` | DB lease, monotonic fence | `LeaderElectionAndShedLockTest` |
| `p03_shedlock/ShedLockConfig`, `SettlementBatchJob` | Cluster-wide cron | `shedLockRunsTheJobOnOnlyOneInstanceAtATime` |
| `p04_hashing/ConsistentHashRing` | Ring + vnodes + replicas | `HashingAndRateLimitTest` |
| `p05_ratelimit/TokenBucketRateLimiter`, `RedisTokenBucket` | Local and distributed token bucket | `HashingAndRateLimitTest`, `RedisCoordinationTest` |

---

## 4. Pitfalls

0. **Rate-limiter edge cases (fixed here).** A clock stepping backwards produced a negative refill, which drained tokens and locked keys out. Elapsed time is now clamped at 0, in both the Java and the Redis Lua versions. Buckets for every key ever seen also grew without bound. `evictFullBuckets()` drops buckets that have refilled to capacity: a full bucket behaves exactly like an absent one, so eviction never changes a decision.
1. **Believing a Redis lock guarantees exclusivity.** GC pauses, failover with async replication, and clock jumps all break it.
2. **Releasing without an owner check.** You delete someone else's lock.
3. **`SETNX` then `EXPIRE` as two commands.** A crash leaves a lock that never expires.
4. **A fence that resets.** That was this repo's bug: deleting the lease row.
5. **Long ShedLock jobs with a short `lockAtMostFor`.** Two instances end up running concurrently.
6. **Rate limiting by IP only.** NATed customers share a limit, and attackers rotate IPs.
7. **Client-side timestamps in distributed rate limiting.** Skew lets clients bypass the limit.

---

## 5. Interview Q&A

### Fundamentals

**Q1. What is a distributed lock, and how would you implement one with Redis?**
Mutual exclusion across processes. Acquire with `SET key owner NX PX ttl`. Release with a Lua script that deletes only if the value equals your owner id. Renew periodically if the work takes longer than the TTL.

**Q2. What is a fencing token?**
A monotonically increasing number issued on each lock acquisition. The protected resource rejects operations carrying a token lower than the highest it has seen. That turns a stale lock holder's writes into no-ops.

**Q3. What is leader election, and when do you need it?**
Choosing exactly one instance to perform a role continuously: an outbox relay, a scheduler, a partition owner. Implement it with leases (DB row, Kubernetes Lease, etcd/ZooKeeper) and heartbeats.

**Q4. What does ShedLock do?**
It makes a `@Scheduled` method run on only one instance per trigger, using a shared lock row (JDBC, Redis, Mongo). It does not queue missed runs and does not fail over mid-run.

**Q5. What is consistent hashing?**
Mapping keys and nodes onto a hash ring, where each key belongs to the next node clockwise. Adding or removing a node only moves keys in the adjacent range, about K/N keys.

### Intermediate

**Q6. Why can a lock with a TTL fail to provide mutual exclusion?**
The holder can pause (GC, VM freeze, network partition) beyond the TTL. The lock expires, another client acquires it, and the original resumes believing it still holds the lock. Only checks on the resource side (fencing or CAS) prevent the damage.

**Q7. ZooKeeper/etcd vs Redis for coordination?**
ZooKeeper and etcd use consensus (ZAB, Raft). Linearisable writes, sessions or leases tied to liveness, ephemeral nodes or leases, watches, and natural fencing via zxid or revision. Redis replicates asynchronously, so a failover can lose a lock. Use Redis for rate limits and efficiency locks, and ZooKeeper, etcd or the DB for correctness.

**Q8. How does the DB lease elector avoid two leaders?**
- Candidates `SELECT ... FOR UPDATE` the lease row, so they are serialised.
- Takeover happens only if the lease has expired, and it increments the fence.
- The leader renews before expiry.
- Every leader action carries the fence, so a deposed leader's late writes are rejected.

**Q9. Explain token bucket vs leaky bucket.**
A token bucket accumulates tokens up to a capacity, which allows bursts while enforcing an average rate. A leaky bucket queues requests and drains them at a constant rate. Output is smooth and there are no bursts, but queued requests add latency.

**Q10. How do you implement a distributed rate limiter correctly?**
- Atomic read-modify-write in Redis via Lua, with server time.
- Key per client and route.
- A TTL on the keys.
- Fail open or closed by design: usually open for availability, closed for expensive or abusive endpoints.
- A local pre-limiter to reduce Redis round trips.

### Senior

**Q11. You must guarantee that only one instance submits the daily settlement file to the bank. Design it.**
- **Coordination:** ShedLock or leader election to avoid duplicate *work*.
- **Correctness:**
  - A `settlement_batch(date)` row with a unique constraint and states `CREATED → SUBMITTING → SUBMITTED`, using CAS transitions (`UPDATE ... WHERE state = 'CREATED'`).
  - The bank file has a unique file reference, so the bank rejects duplicates.
  - Fence-protected writes.
- **Recovery:** a `SUBMITTING` row older than N minutes triggers status reconciliation with the bank before any resubmission.

**Q12. How would you shard WebSocket connections or an in-memory cache across a changing set of pods?**
Consistent hashing on the user or key with virtual nodes. Membership comes from service discovery (Kubernetes endpoints). When the pod set changes, only about 1/N of keys move, and clients reconnect or rewarm only for those. Use bounded-load consistent hashing to avoid hot nodes.

**Q13. How do you choose rate limits for a public payments API?**
- Base them on capacity (load tests), fairness (per-client quotas by tier) and abuse patterns.
- Use different limits for reads and writes, and stricter ones for auth endpoints.
- Allow bursts for batch clients.
- Return informative headers, monitor 429 rates per client, and allow exemptions through configuration.
- Pair this with load shedding (module 12) for global protection.

**Q14. Describe Kleppmann's critique of Redlock.**
Redlock assumes bounded network delay, process pauses and clock drift. Any of these can violate safety. It also provides no fencing token. For efficiency it is overkill (a single Redis instance is enough). For correctness it is insufficient (use consensus plus fencing).

### Scenario

**Q15. A nightly job ran twice and double-paid interest.**
1. Check whether ShedLock was missing, or `lockAtMostFor` was shorter than the run time so a second instance started.
2. Check for clock skew, and for a job triggered manually during the run.
3. Fix: idempotency at the data level. Add a unique `(account, accrual_date)` on interest postings, and process "accounts not yet accrued for date X".
4. Reverse the duplicates with reversing journals.

**Q16. After a network partition, two outbox relays both claimed leadership.**
The old leader did not notice it had lost its lease: no renew check before acting, or a long GC pause. Fixes:
- Check lease validity before each batch, and stop when a renew fails.
- Include the fence in claims (`UPDATE outbox SET claimed_by_fence = ? WHERE fence < ?`).
- Rely on consumer idempotency as the final defence.

**Q17. The Redis primary failed over and some rate limits reset. Is that a problem?**
Usually it is acceptable. Rate limits tolerate brief inaccuracy. If limits are contractual or protect against fraud, use Redis with AOF and `WAIT`, or accept a fail-closed mode during failover for sensitive endpoints. Document the choice.

---

## 6. Hands-on drills

1. Add a fence check to `SettlementBatchJob` so it writes only if its token is the current one.
2. Implement rendezvous hashing and compare key movement with the ring.
3. Implement a sliding-window-counter limiter and compare edge bursts with a fixed window.
4. Make `LeaseLeaderElector` expose `isLeader()` that returns false once `expires_at < now`, even without a DB call.
