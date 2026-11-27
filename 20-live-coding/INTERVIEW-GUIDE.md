# 20 Live Coding: Interview Guide

> Four classic timed live-coding tasks: an LRU cache, a sliding-window hit counter, Java Streams over transactions, and a thread-safe bank transfer. Each comes with a talk track, the expected solution shape, edge cases, and follow-up questions with answers.
> Code: `com.fintech.livecoding` · Run: `mvn -q test -pl 20-live-coding`

---

## 1. How live coding is scored

Interviewers watch **process** as much as the result:

1. **Clarify.** Ask about inputs, sizes, concurrency, money rules and error behaviour.
2. **Sketch.** Name the data structure and its complexity before typing.
3. **Test-first thinking.** Say the edge cases out loud.
4. **Code incrementally.** Get it compiling, get it working, then refine.
5. **Verify.** Walk through an example and run the tests.
6. **Discuss.** Concurrency, scale and production hardening.

**Practise** by deleting a class's method bodies and making its test green within the timebox, talking the whole time.

---

## 2. Task 1: LRU cache (20 min), `LruCache`

**Prompt.** Implement `get(key)` and `put(key, value)` in O(1). When the cache reaches capacity, evict the least recently used entry.

**Shape.**

```
HashMap<K, Node> + doubly linked list with head/tail sentinels
get:  node = map.get(k); if null → miss; moveToFront(node); return value
put:  if exists → update value, moveToFront
      else → if size == capacity → remove tail.prev (map + list); insert new node at front
```

**Shortcut to mention.** `new LinkedHashMap<>(cap, 0.75f, true)` with `removeEldestEntry` overridden (`linkedHashMapVersionBehavesTheSame`).

**Edge cases tested:**
- An update refreshes recency without growing the cache (`updateRefreshesRecencyWithoutGrowing`).
- Capacity 1, and invalid capacities 0 or negative (`capacityOneAndInvalidCapacity`).
- A synchronised wrapper stays consistent under concurrent use (`synchronizedViewStaysConsistentUnderConcurrency`).

**Follow-ups.**
- *Make it concurrent at scale?* A single lock serialises everything. Stripe by key hash into N segments, each its own LRU. Better: use Caffeine, which uses W-TinyLFU and concurrent buffers for recency updates.
- *Why sentinels?* No null checks at the ends, so there are fewer bugs.
- *Add a TTL?* Store `expiresAt` per node, and treat expired entries as misses on `get`. Optionally run a background sweep, or keep a timer wheel.
- *LRU vs LFU?* LRU suffers under scan patterns, where one big scan evicts the hot set. LFU remembers frequency but adapts slowly. TinyLFU combines both.

---

## 3. Task 2: hit counter (15 min), `HitCounter`

**Prompt.** `hit(timestamp)` records a hit. `count(timestamp)` returns the hits in the last 300 seconds.

**Shape.**

```
int[300] counts; long[300] seconds;      // circular buckets, constant memory
hit(t):   i = t % 300; if seconds[i] != t → seconds[i] = t, counts[i] = 0 (lazy reset); counts[i]++
count(t): sum counts[i] where t - seconds[i] < 300
```

**Edge cases tested:**
- Hits older than the window are forgotten (`countsWithinTheWindowAndForgetsOlderHits`).
- A bucket reused after a full cycle resets its old count (`bucketReuseAfterAFullCycleResetsTheOldCount`).
- Millions of hits in one second still use constant memory (`manyHitsInOneSecondUseConstantMemory`). A queue of timestamps would grow without bound.

**Follow-ups.**
- *Thread-safety?* Use `AtomicIntegerArray` with care around the reset, or synchronise per bucket, or use `LongAdder`s per bucket with a CAS on the second.
- *Distributed?* One Redis key per second (`INCR` + `EXPIRE 301`), and `MGET` the last 300 keys. Or a sorted set per merchant.
- *Per-merchant counters?* `Map<merchant, HitCounter>`, with eviction of idle merchants.
- *Millisecond precision?* Use coarser buckets (an approximate sliding window), or a sliding-window counter weighted across two windows.

---

## 4. Task 3: streams (25 min), `TransactionStreams`

**Prompt.** Over a `List<Transaction>` (id, account, merchant, category, amount, status, time), answer a series of questions.

| Question | Idiom |
|---|---|
| Total per account | `groupingBy(Transaction::account, reducing(ZERO, Transaction::amount, BigDecimal::add))` |
| Count per status | `groupingBy(status, () -> new EnumMap<>(Status.class), counting())` |
| Approved vs declined | `partitioningBy(t -> t.status() == APPROVED)` |
| Top 3 merchants by volume, with tie-break | Group, then `entrySet().stream().sorted(comparing(Entry::getValue).reversed().thenComparing(Entry::getKey)).limit(3)` |
| Average amount | Sum with `BigDecimal` and divide with an explicit scale and `RoundingMode`. **Not** `averagingDouble`. |
| All tags across transactions | `flatMap(t -> t.tags().stream()).distinct()` |
| Index by id | `toMap(Transaction::id, identity())`, which **throws on duplicates**. That is deliberate: duplicates are a data error (`duplicateIdsAreADataError`). Or pass a merge function if duplicates are legitimate. |

Tests: `groupingAndReducing`, `averagesSearchesAndFlatMap`, `duplicateIdsAreADataError`.

**Follow-ups.**
- *Parallel streams?* Only for CPU-bound work on large, cheaply splittable sources (ArrayList, arrays), with no shared mutable state and no blocking. They run on the common ForkJoinPool. They rarely help in request handling.
- *Why not `averagingDouble` for money?* It converts to binary floating point and loses exactness.
- *`Collectors.teeing`?* Two collectors in one pass, merged (Java 12+). For example, min and max together.
- *Streams vs loops?* Streams for declarative transformations. Loops when you need early exit with complex state, or checked exceptions.

---

## 5. Task 4: bank transfer (30 min), `Bank`

**Prompt.** Implement `transfer(transferId, from, to, amount)`: thread-safe, no deadlocks, idempotent, with an audit journal.

**Talk track:**
1. "Money is `BigDecimal` with scale 2. More decimals is rejected, not rounded silently."
2. "Validate first: amount > 0, from ≠ to, both accounts exist. We never take locks for bad input."
3. "Lock both accounts in a **global order** (by id), so A→B and B→A cannot deadlock."
4. "**Idempotency:** reserve the transfer id *first*, atomically, with `putIfAbsent`. The first caller executes, and every other caller with that id waits for the same outcome."
5. "Debit with an overdraft check, credit, then append journal legs. The journal is the audit trail."
6. "Prove it with a concurrent test where the total money never changes."

```java
private final Map<String, CompletableFuture<Receipt>> processed = new ConcurrentHashMap<>();

public Receipt transfer(String transferId, String fromId, String toId, BigDecimal amount) {
    CompletableFuture<Receipt> mine = new CompletableFuture<>();
    CompletableFuture<Receipt> existing = processed.putIfAbsent(transferId, mine);
    if (existing != null) return existing.join();               // replay, or wait for the in-flight attempt
    try {
        Receipt r = execute(transferId, fromId, toId, amount);  // validate, lock in id order, move, journal
        mine.complete(r);
        return r;
    } catch (RuntimeException e) {                              // unexpected failure: free the id for a retry
        processed.remove(transferId, mine);
        mine.completeExceptionally(e);
        throw e;
    }
}
```

**Tests:**
- `happyPathWithJournal`
- `validationAndIdempotency`
- `concurrentOppositeTransfersConserveMoneyWithoutDeadlock`
- `concurrentReplaysOfOneTransferIdMoveMoneyOnce`
- `oneTransferIdReusedOnDifferentAccountPairsMovesMoneyOnlyOnce`

**A subtle point (a real bug, found and fixed here).** Many candidates check the id before locking and then re-check it under the account locks. That only serialises callers that share an account pair. If the same id is reused on A→B and C→D, the two calls take disjoint locks, both pass the re-check, and both move money. The old version of this class did exactly that: the regression test moved 21.30 instead of 20.00. Reserving the id before taking any account lock closes the gap. A real service does the same thing with a unique key on the idempotency table (module 07).

**Follow-ups.**
- *In a real service?* Use DB row locks in id order or optimistic `@Version` (module 06), an idempotency-key table (module 07), and a double-entry ledger (module 07).
- *Multi-currency?* Add an FX leg through currency position accounts, with each currency's legs balancing.
- *Fees?* Three postings: debit the sender for amount + fee, credit the receiver for the amount, credit fee revenue for the fee.
- *Reversals?* A compensating transfer that references the original. Never edit history.

---

## 6. Rapid-fire Java questions that come up during live coding

**`HashMap` internals?** An array of buckets. The index is `hash ^ (hash >>> 16)` masked by `n−1`. Collisions form a linked list, which becomes a red-black tree after 8 entries (when capacity ≥ 64). The map resizes at 0.75 load, doubling and splitting buckets. Keys need consistent `equals`/`hashCode` and should be immutable.

**`ConcurrentHashMap` vs `Collections.synchronizedMap`?** CHM uses CAS for empty bins and locks individual bins for updates, so reads never block. It offers atomic `compute`/`merge` and allows no null keys or values. A synchronised map uses one global lock.

**`equals`/`hashCode` contract?** Equal objects must have equal hash codes. Records generate both. Never use mutable fields as keys.

**`BigDecimal` traps?**
- `new BigDecimal(0.1)` is inexact. Use `BigDecimal.valueOf` or a String.
- `equals` considers scale.
- `divide` without a scale throws on non-terminating results, such as 1/3.

**`Comparable` vs `Comparator`?** Natural order vs external orders. Compose with `comparing(...).thenComparing(...).reversed()`, and keep consistency with `equals` in mind for sorted sets.

**Checked vs unchecked exceptions in streams?** Lambdas cannot throw checked exceptions. Wrap them, or use loops.

---

## 7. Hands-on drills

1. Implement `LruCache` with a TTL and an injected `Clock`. Add tests.
2. Make `HitCounter` thread-safe and prove it with a hammer test.
3. Add "monthly spend per category per account" as a nested `groupingBy` returning `Map<Account, Map<YearMonth, BigDecimal>>`.
4. Add fees and a multi-currency FX leg to `Bank`, keeping the money-conservation test green per currency.
