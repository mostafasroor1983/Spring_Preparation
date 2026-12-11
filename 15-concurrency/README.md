# 15 Concurrency: CompletableFuture, virtual threads, thread-safety, deadlock-safe transfer

**Package:** `com.fintech.concurrency` · **Run:** `mvn -q test -pl 15-concurrency`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

| Topic | Code | Test |
|---|---|---|
| CompletableFuture fan-out | `p03_async/FxQuoteService` (dedicated executor, `completeOnTimeout`, `exceptionally`, `allOf`, `thenCombine`, hedged `firstQuote`) | parallel latency, slow/failing providers dropped, error propagation, backpressure |
| Virtual threads | `p04_vthreads/VirtualThreads` (reflective on `--release 17`, Java 21 runtime) | 10,000 blocking tasks in ~1 sleep; skipped on a Java 17 runtime |
| Thread-safety | `p01_safety/Counters`, `DailyLimitTracker` (check-then-act vs `compute`), immutable `Money` | lost updates, limit overrun under race, atomic per-key ops |
| Deadlock-safe transfer | `p02_transfer/TransferService` (naive, ordered, tryLock + backoff) | deadlock detected via `ThreadMXBean`, 320k random ordered transfers conserve money |

**Java 17 vs virtual threads:** the stack pins Java 17 and virtual threads are Java 21. The code compiles against the 17 API and calls `Executors.newVirtualThreadPerTaskExecutor()` reflectively when the runtime is 21+. The virtual-thread test is skipped under JDK 17 and passes under a JDK 21 runtime (`JAVA_HOME=<jdk21> mvn -q test -pl 15-concurrency`).

## Rules of thumb

- **Never block the common pool.** `supplyAsync(task)` without an executor uses `ForkJoinPool.commonPool()` (CPU-sized, JVM-wide). I/O goes on a dedicated, bounded executor (or virtual threads).
- **Every future needs a deadline.** `orTimeout` (fails) or `completeOnTimeout` (default value).
- **Bounded queues + a rejection policy.** Unbounded queues turn overload into latency and OOM.
- **Atomicity is about the whole check-then-act.** `ConcurrentHashMap` makes single calls safe, not sequences; use `compute`/`merge`, or a lock around the sequence.
- **Lock ordering** prevents deadlock; `tryLock` with timeout + jitter recovers from contention; keep critical sections tiny and never call remote services while holding a lock.
- **Prefer immutability** (records, final fields) and confinement (`ThreadLocal`, per-request objects) to sharing.

## Virtual threads (Java 21)

- Cheap (KBs, not MBs); park on blocking I/O and free the carrier thread. Great for thread-per-request blocking code (JDBC, RestClient). Boot 3.2: `spring.threads.virtual.enabled=true`.
- Do **not** pool them; create one per task. Limit concurrency to downstreams with semaphores instead (the DB pool is still 10-50 connections!).
- **Pinning:** blocking inside `synchronized` (before JDK 24) or native frames pins the carrier. Use `ReentrantLock` in hot paths; diagnose with `-Djdk.tracePinnedThreads=full`.
- `ThreadLocal` works but millions of threads x big thread-locals = memory; prefer scoped values (preview) or passing context.
- No benefit for CPU-bound work.

## Interview Q&A

**Q: `thenApply` vs `thenCompose` vs `thenCombine`?** Map a value; flat-map to another future (sequential dependency); join two independent futures.

**Q: `handle` vs `exceptionally` vs `whenComplete`?** `exceptionally` recovers from errors only; `handle` sees value or error and returns a new value; `whenComplete` observes without changing the result.

**Q: `synchronized` vs `ReentrantLock`?** Lock adds tryLock, timeouts, interruptibility, fairness, multiple conditions; `synchronized` is simpler and auto-released. With virtual threads (pre-JDK 24) prefer `ReentrantLock` around blocking calls.

**Q: `volatile` vs `AtomicLong`?** `volatile` gives visibility and ordering but not atomic read-modify-write; `AtomicLong` gives CAS-based atomicity.

**Q: How do you find a deadlock in production?** `jstack`/`jcmd Thread.print` shows "Found one Java-level deadlock", `ThreadMXBean.findDeadlockedThreads()` in a watchdog, thread dump analysis in APM. Database deadlocks are reported by the DB (module 06).

**Q: What does `ConcurrentHashMap.compute` lock?** The bin for that key (fine-grained); keep the remapping function short and free of other map operations on the same map (can deadlock or throw `IllegalStateException`).
