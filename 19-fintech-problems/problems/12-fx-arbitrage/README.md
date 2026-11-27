# P12: Detect FX arbitrage

**Code:** `src/main/java/com/fintech/problems/p12_fx_arbitrage/ArbitrageDetector.java` · **Test:** `src/test/java/com/fintech/problems/p12_fx_arbitrage/ArbitrageDetectorTest.java`

## Problem

Find a cycle of conversions whose rate product exceeds 1.

## Approach

Weight each edge -ln(rate); a profitable cycle is a negative cycle. Bellman-Ford from a virtual source; if the V-th iteration still relaxes, walk predecessors to extract the cycle. Verify with exact BigDecimal products.

## Complexity

O(V x E).

## Edge cases covered by the tests

- consistent markets (none)
- floating-point noise (epsilon)
- fees/spreads make most cycles unprofitable
- stale quotes create false positives

## Follow-up questions

- Why logs? (turns products into sums)
- How would you use this defensively in a pricing engine? (detect inconsistent quotes before publishing)

## How to practise

Delete the body of `ArbitrageDetector`, keep the signatures, and make `ArbitrageDetectorTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
