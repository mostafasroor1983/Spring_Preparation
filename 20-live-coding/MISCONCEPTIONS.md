# 20 Live Coding: Misconceptions and Advanced Topics

> The four classic live-coding tasks and the "obvious" solutions that fail under concurrency, scale or money rules, with the minimal correct version and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "An LRU cache is a `HashMap` plus a timestamp per entry." (LRU)

**Why it fails.** Finding the least recently used entry then means scanning all entries: O(n) per eviction. The interviewer asked for O(1).

```java
// Right: HashMap<K, Node> + a doubly linked list (most recent at the head), with sentinels
get: node = map.get(k); moveToFront(node)            // O(1)
put: if full → remove tail.prev from list and map; insert at the head
// or the library answer: new LinkedHashMap<>(cap, 0.75f, true) { removeEldestEntry(...) }
```

**Rule.** Know both: build it from a map plus a list, and name `LinkedHashMap(accessOrder=true)`. An update must refresh recency without growing the cache.

**Proven by:** `LruCacheTest.evictsLeastRecentlyUsed`, `LruCacheTest.updateRefreshesRecencyWithoutGrowing`, `LruCacheTest.linkedHashMapVersionBehavesTheSame`, `LruCacheTest.capacityOneAndInvalidCapacity`

### M2. "Store every hit's timestamp in a queue." (hit counter)

**Why it fails.** Memory grows with traffic: a million hits a second means a million timestamps. Under a burst the counter itself becomes the outage.

```java
Deque<Long> hits                                         // Wrong: O(hits) memory
int[] counts = new int[300]; long[] seconds = new long[300];
i = t % 300; if (seconds[i] != t) { seconds[i] = t; counts[i] = 0; } counts[i]++;   // Right: O(window)
```

**Rule.** Use circular buckets with lazy reset. Memory depends on the window, not on the traffic.

**Proven by:** `HitCounterTest.manyHitsInOneSecondUseConstantMemory`, `HitCounterTest.bucketReuseAfterAFullCycleResetsTheOldCount`, `HitCounterTest.countsWithinTheWindowAndForgetsOlderHits`

### M3. "`Collectors.toMap` and `averagingDouble` are fine for transactions." (streams)

**Why it fails.**
- `toMap` **throws** on a duplicate key, which is good if duplicates are a data error, and a crash if you didn't expect them.
- `averagingDouble` converts money to binary floating point.

```java
txs.stream().collect(averagingDouble(t -> t.amount().doubleValue()))     // Wrong for money
BigDecimal sum = txs.stream().map(Tx::amount).reduce(ZERO, BigDecimal::add);
sum.divide(BigDecimal.valueOf(txs.size()), 2, HALF_EVEN);                // Right: explicit scale and rounding
```

**Rule.** Reduce money as `BigDecimal` with an explicit `RoundingMode`. Decide deliberately whether duplicate keys are an error (`toMap`) or need a merge function.

**Proven by:** `TransactionStreamsTest.averagesSearchesAndFlatMap`, `TransactionStreamsTest.duplicateIdsAreADataError`, `TransactionStreamsTest.groupingAndReducing`

### M4. "Check the transfer id, then lock the accounts, then re-check under the lock: idempotent." (bank)

**Why it fails.** The re-check only serialises callers that share the **same accounts**. The same transfer id reused on A→B and C→D takes *disjoint* locks, both pass the re-check, and both move money. This repo's solution had exactly that bug: the regression test moved 21.30 instead of 20.00.

```java
if (processed.containsKey(id)) return ...; lock(a, b); if (processed.containsKey(id)) return ...;   // Wrong

CompletableFuture<Receipt> mine = new CompletableFuture<>();
CompletableFuture<Receipt> existing = processed.putIfAbsent(id, mine);   // Right: reserve the id FIRST
if (existing != null) return existing.join();                           // later callers get the same outcome
```

**Rule.** Make idempotency atomic on the *id*, before any other lock. A real service does the same with a unique key in the database.

**Proven by:** `BankTest.oneTransferIdReusedOnDifferentAccountPairsMovesMoneyOnlyOnce`, `BankTest.concurrentReplaysOfOneTransferIdMoveMoneyOnce`

### M5. "Lock `from` then `to`; transfers are short so deadlocks won't happen." (bank)

**Why it fails.** Deadlocks don't need long transactions, only opposite orders. A→B and B→A running together deadlock eventually, guaranteed under load.

**Rule.** Lock in one global order (by account id). Validate amount, accounts and same-account *before* locking.

**Proven by:** `BankTest.concurrentOppositeTransfersConserveMoneyWithoutDeadlock`, `BankTest.validationAndIdempotency`

---

## Advanced topics made clear

### A1. The live-coding sequence that scores

1. Clarify: sizes, concurrency, money rules (scale, rounding, negatives).
2. Name the structure and its complexity *before* typing.
3. Say the edge cases: empty, capacity 1, duplicates, the boundary second.
4. Make it work simply, then make it correct under concurrency.
5. Prove it with a test that checks an invariant ("total money is conserved"), not just one example.

**Proven by:** `BankTest.happyPathWithJournal`

### A2. Making the LRU concurrent

`Collections.synchronizedMap(new LinkedHashMap<>(..., true))` is correct but serialises every `get`, because in access-order mode a `get` *mutates* the order. At scale, stripe by key hash into N independent caches, or use Caffeine (W-TinyLFU with concurrent recency buffers).

**Proven by:** `LruCacheTest.synchronizedViewStaysConsistentUnderConcurrency`

---

## Takeaway

1. The LRU is a map plus a list, O(1), and an update refreshes recency.
2. The hit counter's memory depends on the window, not the traffic.
3. Streams over money reduce `BigDecimal` with explicit rounding.
4. Bank: validate first, reserve the id atomically, lock in global order, journal every leg, prove conservation.
