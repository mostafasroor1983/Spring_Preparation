# 15 Concurrency: Misconceptions and Advanced Topics

> The Java Memory Model, thread-safety, executors, `CompletableFuture`, virtual threads and deadlocks: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "`count++` is one operation."

**Why it fails.** It is three: read, add, write. Two threads both read 41 and both write 42, so one increment is lost. Run that a million times and the total comes up short.

```java
long count; count++;                                   // Wrong: lost updates
AtomicLong count; count.incrementAndGet();             // Right: CAS
LongAdder count; count.increment();                    // Right, and faster under heavy contention
```

**Rule.** Shared mutable counters need atomics, `LongAdder` or a lock.

**Proven by:** `ThreadSafetyTest.unsafeCounterLosesUpdatesOthersDoNot`

### M2. "`ConcurrentHashMap` makes my map logic thread-safe."

**Why it fails.** Each *single call* is atomic, but a **sequence** of calls is not. "Check the spent amount, then add" lets two requests both pass the daily-limit check.

```java
BigDecimal cur = spent.getOrDefault(c, ZERO);            // check
if (cur.add(amt).compareTo(limit) <= 0) spent.merge(c, amt, BigDecimal::add);   // act: Wrong, races

spent.compute(c, (k, cur) -> {                           // Right: check and act atomically per key
    BigDecimal base = cur == null ? ZERO : cur;
    return base.add(amt).compareTo(limit) > 0 ? base : base.add(amt);
});
```

**Rule.** Compound actions go in `compute`, `merge` or `computeIfAbsent`, or under one lock. Keep the remapping function short and never touch the same map inside it.

**Proven by:** `ThreadSafetyTest.failureInjection_checkThenActLetsCustomersExceedTheDailyLimit`, `ThreadSafetyTest.concurrentHashMapMergeIsAtomicPerKey`

### M3. "`volatile` makes a variable thread-safe."

**Why it fails.** `volatile` gives **visibility** (other threads see the latest write) and **ordering**. It does not make read-modify-write atomic: `volatileCount++` still loses updates.

**Rule.**
- Use `volatile` for flags and publishing an immutable reference.
- Use atomics or locks for compound updates.
- Prefer immutable values: a final-field record is safe to share without any synchronisation.

**Proven by:** `ThreadSafetyTest.immutableMoneyIsSafeToShare`

### M4. "Locking both accounts makes a transfer safe."

**Why it fails.** Lock order matters. Transfer A→B locks A then B, while B→A locks B then A. Each holds one lock and waits for the other forever: a deadlock, with CPU at 0%.

```java
synchronized (from) { synchronized (to) { move(); } }                  // Wrong: opposite transfers deadlock

Account first = from.id() < to.id() ? from : to, second = first == from ? to : from;
synchronized (first) { synchronized (second) { move(); } }             // Right: one global order
// or: tryLock(timeout) on both, release everything and back off with jitter on failure
```

**Rule.** Acquire multiple locks in one global order (breaking *circular wait*), or use `tryLock` with backoff (breaking *hold and wait*).

**Proven by:** `DeadlockSafeTransferTest.failureInjection_naiveLockingDeadlocksAndTheJvmCanDetectIt`, `DeadlockSafeTransferTest.orderedLockingNeverDeadlocksAndConservesMoney`, `DeadlockSafeTransferTest.tryLockWithBackoffCompletesOppositeDirectionTransfers`

### M5. "`supplyAsync` runs my work on a sensible thread pool."

**Why it fails.** Without an executor it uses `ForkJoinPool.commonPool()`: JVM-wide, sized to the CPU cores, and shared with parallel streams. A few blocking HTTP calls there starve everything else in the JVM. A future without a deadline can also wait forever.

```java
supplyAsync(() -> provider.quote(pair))                                   // Wrong: common pool, no deadline
supplyAsync(() -> provider.quote(pair), ioExecutor)                       // Right: dedicated, bounded
    .completeOnTimeout(Optional.empty(), 200, MILLISECONDS)               // deadline per call
    .exceptionally(e -> Optional.empty());                                // a failure drops one quote, not the request
```

**Rule.** I/O goes on a dedicated bounded executor. Every future gets a deadline and an error policy.

**Proven by:** `CompletableFutureTest.parallelFanOutPicksBestAndRunsConcurrently`, `CompletableFutureTest.failureInjection_slowAndFailingProvidersAreDroppedNotFatal`, `CompletableFutureTest.thenCombineJoinsIndependentResultsAndErrorsPropagate`

### M6. "An unbounded queue in front of the pool means no work is ever rejected."

**Why it fails.** An unbounded queue turns overload into ever-growing latency, and eventually an `OutOfMemoryError`. `Executors.newFixedThreadPool` uses exactly such a queue.

```java
Executors.newFixedThreadPool(8)                                            // Wrong: unbounded LinkedBlockingQueue
new ThreadPoolExecutor(8, 8, 0, SECONDS, new ArrayBlockingQueue<>(100),
                       new ThreadPoolExecutor.CallerRunsPolicy());          // Right: bounded + backpressure
```

**Rule.** Bound every queue, and choose the rejection policy deliberately: `CallerRunsPolicy` for backpressure, `AbortPolicy` to return 503.

**Proven by:** `CompletableFutureTest.boundedQueueWithCallerRunsAppliesBackpressure`

### M7. "Virtual threads remove the need to think about concurrency limits."

**Why it fails.** Virtual threads make *waiting* cheap. They do not make your **database** bigger: 10,000 virtual threads still share 10–50 connections. Before JDK 24, blocking inside `synchronized` also **pins** the carrier thread, which wipes out the benefit.

**Rule.**
- Use virtual threads for blocking I/O, one per task, never pooled.
- Bound downstream concurrency with semaphores or pool sizes.
- Prefer `ReentrantLock` around blocking calls.
- They give no gain for CPU-bound work.

**Proven by:** `VirtualThreadsTest.tenThousandBlockingTasksFinishInAboutOneSleepOnVirtualThreads`, `VirtualThreadsTest.fallbackOnJava17IsABoundedPlatformPool`

---

## Advanced topics made clear

### A1. Happens-before in five edges

A write is guaranteed visible to another thread only across a *happens-before* edge:
1. Unlocking a monitor → a later lock of the same monitor.
2. A volatile write → a later volatile read of the same variable.
3. `Thread.start()` → everything the new thread does.
4. Everything a thread does → `join()` on it returning.
5. A future's completion → `get()`/`join()` returning; also, final fields set in a constructor are visible to anyone who sees the published object.

No edge, no guarantee: the reader may see stale or reordered values forever.

### A2. Hedged requests cut tail latency

```java
CompletableFuture.anyOf(callReplica1(), callReplica2())   // idempotent reads only
```

Sending to a second replica after about p95 trims the p99 dramatically, at the cost of a little extra load. Budget it, for example at most 5% extra requests.

**Proven by:** `CompletableFutureTest.hedgedRequestReturnsTheFastestAnswer`

### A3. The four Coffman conditions

A deadlock needs **all four**: mutual exclusion, hold-and-wait, no preemption and circular wait. Lock ordering breaks circular wait, and `tryLock` with backoff breaks hold-and-wait. Detect deadlocks with `ThreadMXBean.findDeadlockedThreads()`, or `jcmd <pid> Thread.print`.

---

## Takeaway

1. Use atomics for counters, and `compute`/`merge` for check-then-act.
2. `volatile` gives visibility, not atomicity. Prefer immutable values.
3. Lock in a global order, or `tryLock` with backoff.
4. Dedicated bounded executors, deadlines on every future, bounded queues.
5. Virtual threads make waiting cheap, but downstream limits still apply.
