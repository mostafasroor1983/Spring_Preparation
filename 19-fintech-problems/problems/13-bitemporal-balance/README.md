# P13: Balance as of a date (bitemporal)

**Code:** `src/main/java/com/fintech/problems/p13_bitemporal_balance/BitemporalBalance.java` · **Test:** `src/test/java/com/fintech/problems/p13_bitemporal_balance/BitemporalBalanceTest.java`

## Problem

Answer 'balance at T' fast, and 'what did we report for T as known at K' for audits after backdated corrections.

## Approach

Postings sorted by value time with prefix sums: binary search for current-knowledge queries. Each posting also carries recorded-at; the bitemporal query filters on both axes so past reports are reproducible.

## Complexity

O(log n) current queries (after O(n) rebuild on backdated insert), O(n) bitemporal queries.

## Edge cases covered by the tests

- inclusive boundaries
- backdated fees
- same timestamp ordering
- daily snapshots for very long histories

## Follow-up questions

- Valid time vs transaction time; SQL:2011 temporal tables
- Why must statements be reproducible? (regulators, disputes)

## How to practise

Delete the body of `BitemporalBalance`, keep the signatures, and make `BitemporalBalanceTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
