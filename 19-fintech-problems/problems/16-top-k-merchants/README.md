# P16: Top-K merchants by volume

**Code:** `src/main/java/com/fintech/problems/p16_top_k_merchants/TopMerchants.java` · **Test:** `src/test/java/com/fintech/problems/p16_top_k_merchants/TopMerchantsTest.java`

## Problem

Report the K merchants with the highest processed volume over a stream.

## Approach

Aggregate in a hash map; for a query keep a size-K min-heap of (volume, merchant) and output it sorted. Deterministic tie-break by name.

## Complexity

Ingest O(1), query O(n log k).

## Edge cases covered by the tests

- k > n
- ties
- k = 0
- concurrent ingestion (ConcurrentHashMap.merge)

## Follow-up questions

- Unbounded merchants and memory? (Count-Min Sketch + heap, approximate)
- Distributed top-K: merge per-partition candidates

## How to practise

Delete the body of `TopMerchants`, keep the signatures, and make `TopMerchantsTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
