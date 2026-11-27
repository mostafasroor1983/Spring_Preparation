# 15 Concurrency: Interview Guide

> The Java Memory Model, thread-safety (races, check-then-act, atomics, `ConcurrentHashMap.compute/merge`, immutability), executors and backpressure, `CompletableFuture` composition (timeouts, hedging, fan-out), virtual threads, and deadlock-safe money transfers.
> Code: `com.fintech.concurrency` · Run: `mvn -q test -pl 15-concurrency` (Java 21 runtime additionally runs the virtual-thread test)

---

## 1. The 60-second pitch

Concurrency bugs in fintech mean **money appears or disappears**:

- lost updates on counters
- daily limits exceeded through check-then-act races
- deadlocked transfers

The tools:

| Tool | Use |
|---|---|
| Immutability | Values that are safe to share |
| Atomic per-key operations (`compute`, `merge`) | Read-modify-write on shared maps |
| Lock ordering, or `tryLock` with backoff | Avoiding deadlock |
| Dedicated bounded executors with deadlines | Keeping async work under control |
| Virtual threads | Blocking I/O at scale, still bounded by downstream capacity |

Each failure is reproduced in a test, and each fix is proven, including 320k random concurrent transfers that conserve the total money.

---

## 2. Core concepts in depth

### 2.1 Java Memory Model essentials

| Concept | Meaning |
|---|---|
| **Visibility** | Without a *happens-before* edge, a thread may never see another thread's write (CPU caches, reordering). |
| **Atomicity** | `count++` is read, add, write: three steps that can interleave. |
| **Ordering** | The compiler and CPU may reorder instructions unless a happens-before edge forbids it. |
| **Happens-before edges** | Unlock → later lock of the same monitor. Volatile write → later volatile read. `Thread.start`. `Thread.join`. Future completion → `get`. Writes to final fields at the end of a constructor. |

- **`volatile`** gives visibility and ordering, **not** atomic read-modify-write.
- **`AtomicLong`** gives CAS-based atomic operations. **`LongAdder`** gives striped counters that are faster under contention, with sums that are not a snapshot.
- **Safe publication** happens through final fields, volatile, locks or concurrent collections. Double-checked locking needs `volatile`.

### 2.2 Thread-safety demonstrations (`ThreadSafetyTest`)

| Test | Bug, then fix |
|---|---|
| `unsafeCounterLosesUpdatesOthersDoNot` | `long count++` loses updates. `synchronized`, `AtomicLong` and `LongAdder` do not. |
| `failureInjection_checkThenActLetsCustomersExceedTheDailyLimit` | `if (used + amt <= limit) map.put(...)` lets concurrent requests both pass the check. The fix is `map.compute(customer, (k, used) -> ... )`, which is atomic per key. |
| `concurrentHashMapMergeIsAtomicPerKey` | `merge(k, amt, BigDecimal::add)` |
| `immutableMoneyIsSafeToShare` | A `Money` record with final fields: no synchronisation needed |

**`ConcurrentHashMap` caveats:**
- Each single call is atomic. **Sequences of calls are not.**
- `compute` locks the key's bin. Keep the function short, and **never** modify the same map inside it, which can deadlock or throw `IllegalStateException` ("Recursive update").

### 2.3 Executors and backpressure (`boundedQueueWithCallerRunsAppliesBackpressure`)

```java
new ThreadPoolExecutor(core, max, keepAlive, SECONDS,
    new ArrayBlockingQueue<>(100),                       // bounded!
    new ThreadPoolExecutor.CallerRunsPolicy());          // producer slows down instead of OOM
```

| Rejection policy | Effect |
|---|---|
| `AbortPolicy` (default) | Throws `RejectedExecutionException`. Map it to 503. |
| `CallerRunsPolicy` | The submitting thread runs the task: natural backpressure |
| `DiscardPolicy` / `DiscardOldestPolicy` | Silent loss. Rarely acceptable for money. |

- **`Executors.newFixedThreadPool`** uses an **unbounded** `LinkedBlockingQueue`. Under overload it causes latency, then OOM.
- **Sizing:**
  - CPU-bound work: about `cores`.
  - I/O-bound work: `cores × (1 + wait/compute)`. In practice it is bounded by downstream capacity (the DB pool).
- **Never block `ForkJoinPool.commonPool()`.** It is JVM-wide, sized to the cores, and shared with parallel streams.

### 2.4 `CompletableFuture` (`p03_async/FxQuoteService`, `CompletableFutureTest`)

```java
List<CompletableFuture<Optional<Quote>>> calls = providers.stream()
    .map(p -> CompletableFuture.supplyAsync(() -> p.quote(pair), ioExecutor)   // dedicated executor
        .thenApply(Optional::of)
        .completeOnTimeout(Optional.empty(), 200, MILLISECONDS)                // deadline per call
        .exceptionally(e -> Optional.empty()))                                 // failure ≠ fatal
    .toList();
CompletableFuture.allOf(calls.toArray(CompletableFuture[]::new))
    .thenApply(v -> calls.stream().map(CompletableFuture::join).flatMap(Optional::stream)
                         .min(comparing(Quote::rate)));                       // best quote
```

| Test | Shows |
|---|---|
| `parallelFanOutPicksBestAndRunsConcurrently` | Total time ≈ the slowest call, not the sum |
| `failureInjection_slowAndFailingProvidersAreDroppedNotFatal` | Slow and failing providers are dropped |
| `thenCombineJoinsIndependentResultsAndErrorsPropagate` | `thenCombine` |
| `hedgedRequestReturnsTheFastestAnswer` | Hedged requests with `anyOf`: send to 2 replicas and take the first. This cuts tail latency, at the cost of extra load. |

| Method | Purpose |
|---|---|
| `thenApply` | Map the value (sync transform) |
| `thenCompose` | Flat-map to another future (dependent async step) |
| `thenCombine` | Join two independent futures |
| `allOf` / `anyOf` | Wait for all, or for the first |
| `exceptionally` | Recover from an error |
| `handle` | Value or error → new value |
| `whenComplete` | Side effect; the result is unchanged |
| `orTimeout` / `completeOnTimeout` | Fail, or default, after a deadline (Java 9+) |
| `*Async` variants | Run the stage on an executor instead of the completing thread |

**`join()` vs `get()`:** `join` throws an unchecked `CompletionException`. `get` throws checked `ExecutionException` and `InterruptedException`. **`cancel(true)` does not interrupt** the running task in a `CompletableFuture`.

### 2.5 Virtual threads (`p04_vthreads/VirtualThreads`, Java 21)

- **Cheap.** A few KB on the heap. Millions are possible. A blocking call *unmounts* the virtual thread from its carrier, which is a platform thread in a ForkJoinPool.
- **`tenThousandBlockingTasksFinishInAboutOneSleepOnVirtualThreads`** proves that 10k tasks sleeping 100 ms each finish in about 100 ms. The repo targets `--release 17`, so `Executors.newVirtualThreadPerTaskExecutor()` is called **reflectively**. The test is skipped on JDK 17, and `fallbackOnJava17IsABoundedPlatformPool` covers the fallback.
- **Boot 3.2:** `spring.threads.virtual.enabled=true` runs Tomcat, `@Async` and the schedulers on virtual threads.
- **Rules:**
  - **Do not pool virtual threads.** Create one per task.
  - **Bound downstream concurrency** with semaphores. The DB pool is still 10–50 connections.
  - **Pinning:** blocking inside `synchronized` (fixed in JDK 24, JEP 491) or in native frames pins the carrier. Prefer `ReentrantLock` around blocking code. Diagnose with `-Djdk.tracePinnedThreads`.
  - Huge `ThreadLocal`s × millions of threads means memory pressure. Look at `ScopedValue`.
  - There is **no gain** for CPU-bound work.

### 2.6 Deadlock-safe transfers (`p02_transfer/TransferService`, `DeadlockSafeTransferTest`)

```java
// naive: lock(from) then lock(to)  → T1: A→B, T2: B→A ⇒ deadlock
// ordered: always lock lower id first
Account first = a.id() < b.id() ? a : b, second = (first == a) ? b : a;
synchronized (first) { synchronized (second) { from.debit(x); to.credit(x); } }
// tryLock: lock1.tryLock(timeout) && lock2.tryLock(timeout) else release all, sleep(jitter), retry
```

| Test | Shows |
|---|---|
| `failureInjection_naiveLockingDeadlocksAndTheJvmCanDetectIt` | `ThreadMXBean.findDeadlockedThreads()` sees the cycle |
| `orderedLockingNeverDeadlocksAndConservesMoney` | **320,000** random transfers; the sum of balances is unchanged |
| `tryLockWithBackoffCompletesOppositeDirectionTransfers` | `tryLock` with backoff completes opposite-direction transfers |

**Coffman conditions** (all four are needed for deadlock): mutual exclusion, hold-and-wait, no preemption, circular wait. Lock ordering breaks *circular wait*. `tryLock` breaks *hold-and-wait*.

The same principle applies in databases: lock rows in id order (module 06).

---

## 3. Code map

| Class | Concept |
|---|---|
| `p01_safety/Counters` | Unsafe, synchronized, atomic and adder counters |
| `p01_safety/DailyLimitTracker` | Check-then-act bug vs `compute` |
| `p01_safety/Money` | Immutable value |
| `p03_async/FxQuoteService` | Fan-out, timeouts, hedging, dedicated executor |
| `p04_vthreads/VirtualThreads` | Reflective virtual-thread executor with fallback |
| `p02_transfer/Account`, `TransferService` | Naive, ordered and tryLock strategies |

---

## 4. Pitfalls

1. **`supplyAsync` without an executor** for blocking I/O. Starves the common pool.
2. **Futures without timeouts.** Requests hang forever.
3. **Unbounded queues** (`newFixedThreadPool`).
4. **Thinking `ConcurrentHashMap` makes compound actions safe.**
5. **`synchronized` on a value-based or boxed object** (`Integer`, `String` literal). Unrelated code may share the lock.
6. **Holding locks while doing I/O,** or calling unknown or alien methods under a lock.
7. **Pooling virtual threads,** or using them to bypass downstream limits.
8. **Swallowing `InterruptedException`.** Restore the flag with `Thread.currentThread().interrupt()`.
9. **`ThreadLocal` / MDC leaks in pools.** Always clear them in `finally`.

---

## 5. Interview Q&A

### Fundamentals

**Q1. What is a race condition?**
The result depends on the timing of interleaved operations on shared state, for example two threads incrementing a counter or both passing a limit check.

**Q2. `synchronized` vs `ReentrantLock`?**
Both give mutual exclusion and visibility. `ReentrantLock` adds `tryLock`, timeouts, interruptible locking, fairness and multiple `Condition`s, and it does not pin virtual threads. `synchronized` is simpler and released automatically.

**Q3. What does `volatile` guarantee?**
Visibility of writes to other threads, and ordering (no reordering across it). It does not make compound operations such as `x++` atomic.

**Q4. What is a deadlock, and how do you prevent one?**
Threads each wait for a lock another holds, in a cycle. Prevent it with a global lock ordering, `tryLock` with timeout and back-off, holding fewer locks, or lock-free designs.

**Q5. `Runnable` vs `Callable` vs `CompletableFuture`?**
`Runnable` returns nothing and cannot throw checked exceptions. `Callable` returns a value and can throw. A `Future` represents a pending result. `CompletableFuture` adds composition, explicit completion and non-blocking callbacks.

### Intermediate

**Q6. Why is check-then-act on a `ConcurrentHashMap` unsafe, and how do you fix it?**
`get` and `put` are each atomic, but another thread can run between them. Use the atomic per-key methods `compute`, `computeIfAbsent` and `merge`, or lock around the sequence.

**Q7. `thenApply` vs `thenCompose`?**
`thenApply(f)` with `f: T → U` gives `CF<U>`. `thenCompose(f)` with `f: T → CF<U>` flattens to `CF<U>` instead of `CF<CF<U>>`. Use it for dependent async steps.

**Q8. How do you size a thread pool?**
CPU-bound: about the number of cores. I/O-bound: cores × (1 + wait/compute), capped by downstream limits. Always use bounded queues and an explicit rejection policy. Measure queue time and utilisation.

**Q9. What are virtual threads good and bad for?**
Good for high-concurrency blocking I/O in a thread-per-request style, with simple code and no reactive complexity. Bad for CPU-bound work. They do not remove downstream limits. Beware of pinning (pre-JDK 24 `synchronized`) and large `ThreadLocal`s.

**Q10. `AtomicLong` vs `LongAdder`?**
`AtomicLong` does a CAS on one variable, which is precise but contended under heavy writes. `LongAdder` stripes cells per thread and sums them on read: much faster for write-heavy counters, but `sum()` is not an atomic snapshot.

### Senior

**Q11. Design a thread-safe in-memory daily limit service for a single instance.**
- A `ConcurrentHashMap<CustomerDay, BigDecimal>` updated with `compute`, which checks and adds atomically and returns the outcome.
- A key that includes the date in the customer's timezone, to reset per day.
- An eviction job for past days.
- **For multiple instances:** move the state to Redis (a Lua script) or the DB (`UPDATE ... SET used = used + ? WHERE used + ? <= limit`), because in-memory state is per-pod.

**Q12. How would you migrate a blocking Spring MVC service to virtual threads?**
1. Upgrade to Java 21 and Boot 3.2+.
2. Set `spring.threads.virtual.enabled=true`.
3. Replace `synchronized` around blocking calls with `ReentrantLock` (pre-JDK 24).
4. Bound downstream concurrency (Hikari, semaphores for HTTP clients), and check `ThreadLocal` usage.
5. Load test, and watch pinning events (JFR `jdk.VirtualThreadPinned`).

Expect higher throughput for I/O-bound endpoints, and no change for CPU-bound ones.

**Q13. Explain hedged requests and when to use them.**
Send the same idempotent request to a second replica if the first has not answered within roughly p95. Take the first response and cancel the other. It cuts tail latency significantly, at the cost of extra load. Use it only for idempotent reads, with a budget (for example ≤ 5% extra requests).

**Q14. How do you test concurrent code?**
- Hammer tests with many threads and a `CountDownLatch` start gate, asserting invariants (money conserved).
- Deterministic interleaving with latches.
- Deadlock detection with `ThreadMXBean`.
- Stress tools: jcstress for memory-model questions, Lincheck.
- Repeat runs, and run on multi-core CI.

### Scenario

**Q15. A service freezes under load. CPU is 0%, and requests time out.**
Take a thread dump (`jcmd <pid> Thread.print`):
- **"Found one Java-level deadlock"** points to a lock-ordering problem.
- **All threads `WAITING` on the Hikari pool** points to pool exhaustion.
- **All threads blocked on an HTTP client with no timeout** points to a missing timeout.

Fix the root cause, and add timeouts and watchdogs.

**Q16. Customers exceeded their daily limit during a promo spike.**
A check-then-act race: two concurrent requests both read "used = 900, limit = 1000" and both added 100+. Fix it with atomic per-key updates (`compute`) or a conditional DB update, and add a concurrency test like `failureInjection_checkThenActLetsCustomersExceedTheDailyLimit`.

**Q17. After moving to virtual threads, throughput dropped.**
Possible causes:
- Pinning in `synchronized` blocks around I/O.
- Unbounded concurrency overwhelming the DB, so pool waits and timeouts rise.
- CPU-bound work that never benefits.

Use JFR to find pinning, add semaphores, and keep CPU work on platform pools.

---

## 6. Hands-on drills

1. Replace `synchronized` in `TransferService` with `ReentrantLock` and `tryLock(timeout)`. Measure the throughput difference.
2. Add `orTimeout` instead of `completeOnTimeout` and handle the `TimeoutException` explicitly.
3. Write a jcstress-style test showing a non-volatile flag never seen by a spinning thread (it may need `-server` and a busy loop).
4. Run the module with JDK 21 and compare the virtual-thread test against a fixed pool of 200.
