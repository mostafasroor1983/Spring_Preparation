# 20 Live coding

**Package:** `com.fintech.livecoding` · **Run:** `mvn -q test -pl 20-live-coding`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

Four classic tasks, each with a timebox. Practise by deleting the implementation and making the tests pass while talking out loud.

| Task | Timebox | Class | What they are really testing |
|---|---|---|---|
| LRU cache | 20 min | `LruCache` | O(1) design (map + doubly linked list), sentinels, edge cases, knowing `LinkedHashMap(accessOrder=true)`, thread-safety discussion |
| Hit counter | 15 min | `HitCounter` | Sliding window with bounded memory (circular buckets), lazy reset, clock injection |
| Streams | 25 min | `TransactionStreams` | `groupingBy` + downstream collectors, `partitioningBy`, `flatMap`, `toMap` merge function, BigDecimal reduction, sorting with tie-breaks |
| Transfer | 30 min | `Bank` | Validation, BigDecimal scale, atomic debit+credit, lock ordering, idempotency (reserve the id before locking), journal, money conservation test |

## Talk track for the transfer task

1. "Money is `BigDecimal` with scale 2; reject more decimals instead of rounding silently."
2. "Validate first (amount, same account, existence) so we never take locks for bad input."
3. "Lock both accounts in a global order (by id) to avoid A->B / B->A deadlock."
4. "Reserve the transfer id atomically (`putIfAbsent`) before taking any account lock: a re-check under the account locks misses the same id reused on a different account pair."
5. "Write a journal entry per leg; the balance is derived, the journal is the audit trail."
6. "Prove it: a concurrent test that the total money in the system never changes."
7. "In a real service the same ideas map to: DB row locks in id order or optimistic `@Version`, an idempotency-key table, and a double-entry ledger (modules 06 and 07)."

## Common follow-ups

- **LRU:** make it concurrent at scale (segment by key hash, or Caffeine's W-TinyLFU), add TTL, add size-by-weight.
- **Hit counter:** distributed version (Redis `INCR` per second key + `EXPIRE`, or sorted sets), per-merchant counters, memory per key.
- **Streams:** parallel streams (only for CPU-bound, large, splittable data; never with shared mutable state), collector to `EnumMap`, `teeing` (Java 12+).
- **Transfer:** multi-currency (FX leg), fees (three postings), limits, async settlement and reversals.
