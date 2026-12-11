# 11 Distributed Coordination: Misconceptions and Advanced Topics

> Locks, leases, leader election, scheduled jobs, consistent hashing and rate limiting: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "A distributed lock with a TTL guarantees only one process acts at a time."

**Why it fails.** The holder can **pause** longer than the TTL: GC, a VM freeze, a network partition. The lock expires, another process acquires it, then the first wakes up and still believes it holds the lock. Both act.

```
A: acquire(ttl=30s) ...... GC pause 40s ...... write()      ← still thinks it is the owner
B:                     acquire ✓ write()                    ← two writers
```

```java
storage.write(value);                       // Wrong: trusts the lock
storage.write(value, fencingToken);         // Right: storage rejects tokens lower than the highest seen
```

**Rule.** Use locks for **efficiency** (avoid duplicate work). Get **correctness** from fencing tokens or conditional writes on the resource itself.

**Proven by:** `FencedLockTest.failureInjection_pausedClientWithExpiredLockIsFencedOut`, `RedisCoordinationTest.redisLockWithFencingTokens`

### M2. "Releasing a lock is just `DEL key`."

**Why it fails.** If your lock already expired and someone else acquired it, your `DEL` removes **their** lock. Now three processes can run.

```lua
redis.call('DEL', KEYS[1])                                                     -- Wrong
if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end   -- Right: owner check, atomic in Lua
```

**Rule.** Release and renew only if you still own the lock, in one atomic step.

**Proven by:** `FencedLockTest.mutualExclusionAndOwnerOnlyRelease`, `FencedLockTest.renewExtendsOnlyWhileHeld`

### M3. "When a leader resigns, delete its lease row."

**Why it fails.** The fence counter lives in that row. Deleting it restarts the next leader at fence 1, which is *lower* than a stale ex-leader's fence 2. Storage then accepts the stale leader and rejects the real one. This module shipped that bug.

```sql
DELETE FROM leader_lease WHERE name = ? AND holder = ?                          -- Wrong: fence resets
UPDATE leader_lease SET expires_at = EPOCH WHERE name = ? AND holder = ?         -- Right: expire, keep the fence
```

**Rule.** Fencing tokens must be monotonic forever: expire leases, never delete them.

**Proven by:** `LeaderElectionAndShedLockTest.exactlyOneLeaderAndTakeoverAfterLeaseExpiryWithHigherFence`, `FencedLockTest.tokensAreMonotonicAcrossAcquisitions`

### M4. "ShedLock guarantees my nightly job runs exactly once."

**Why it fails.** ShedLock gives **at most once per trigger**:
- If the holder dies mid-run, that run is simply lost. Nobody resumes it.
- If the job runs longer than `lockAtMostFor`, the lock expires and a second instance starts a concurrent run.

```java
// Right: make the job idempotent and restartable at the data level
@SchedulerLock(name = "settlementBatch", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
void run() { settleAllUnsettledFor(date); }     // not "settle today's rows" (which double-settles on a rerun)
```

**Rule.** ShedLock avoids duplicate work. Data-level idempotency (unique keys, state transitions) avoids duplicate money.

**Proven by:** `LeaderElectionAndShedLockTest.shedLockRunsTheJobOnOnlyOneInstanceAtATime`

### M5. "`hash % N` is fine for distributing keys across nodes."

**Why it fails.** Adding one node changes N, and almost every key moves: from 4 to 5 nodes, about 80% move. Caches go cold and sessions break.

**Rule.** Use consistent hashing with virtual nodes. Adding a node moves only about 1/N of the keys.

**Proven by:** `HashingAndRateLimitTest.consistentHashingSpreadsKeysAndMovesOnlyAFractionWhenANodeJoins`

### M6. "A rate limiter only needs a counter per key."

**Why it fails.** There are three traps, and this module had the last two as bugs:
1. **Fixed windows allow double bursts** at the window edge.
2. **A clock stepping backwards** makes the refill negative: tokens drain and the key is locked out.
3. **One bucket per key ever seen** grows without bound in a long-running gateway.

```java
tokens + (now - last) * rate                         // Wrong: negative if the clock steps back
tokens + Math.max(0, now - last) * rate              // Right: clamp elapsed time; never move "last" backwards
limiter.evictFullBuckets();                          // and evict buckets that refilled (full == absent)
```

**Rule.** Use a token bucket with clamped elapsed time and idle eviction. In Redis, use server time and a TTL per key.

**Proven by:** `HashingAndRateLimitTest.tokenBucketAllowsBurstThenRefillsAtSteadyRate`, `HashingAndRateLimitTest.failureInjection_clockSteppingBackwardsNeverDrainsTheBucket`, `HashingAndRateLimitTest.idleFullBucketsAreEvictedSoMemoryIsBoundedByActiveKeys`, `RedisCoordinationTest.redisTokenBucketIsSharedAcrossInstances`

---

## Advanced topics made clear

### A1. Fencing tokens in one picture

```
lock service:  A gets 33 ────── (A paused) ──────────────── A wakes: write(33) ✗ (highest seen: 34)
               B gets 34 ─ write(34) ✓
storage:       remembers max token; rejects anything lower
```

The lock service only needs to hand out increasing numbers. The **resource** enforces safety. ZooKeeper's zxid and etcd's revision give you such numbers for free.

### A2. Leader election with a database lease

```sql
SELECT ... FROM leader_lease WHERE name = ? FOR UPDATE;   -- candidates queue here
-- I hold it      → extend expires_at (renew)
-- expired        → take over: holder = me, fence = fence + 1
-- held by other  → I am a follower
```

The leader renews at about TTL/3 and must **stop acting** the moment a renewal fails. Kubernetes `Lease` objects implement the same idea.

### A3. Redlock does not fix the pause problem

Acquiring the lock on a majority of independent Redis nodes still relies on bounded clock drift and pauses, and it hands out no fencing token. If you need correctness, use consensus (etcd or ZooKeeper) plus fencing. If you only need efficiency, a single Redis instance is enough.

---

## Takeaway

1. Locks give efficiency, fencing gives correctness. Fences only go up.
2. Release only what you own, atomically.
3. ShedLock is at-most-once per trigger, so jobs must be idempotent at the data level.
4. Use consistent hashing for membership changes.
5. Rate limiters clamp time and evict idle state.
