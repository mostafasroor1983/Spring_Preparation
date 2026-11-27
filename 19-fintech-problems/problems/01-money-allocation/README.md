# P01: Split money without losing a cent

**Code:** `src/main/java/com/fintech/problems/p01_money_allocation/MoneyAllocator.java` · **Test:** `src/test/java/com/fintech/problems/p01_money_allocation/MoneyAllocatorTest.java`

## Problem

Split 100.00 three ways, or a fee by 70/30, so that the parts sum EXACTLY to the total.

## Approach

Work in integer minor units. Give each party floor(total x ratio / sum). Distribute the leftover units one by one to the parties with the largest remainders (ties: earliest party). Negative totals (refunds) allocate the absolute value and negate.

## Complexity

O(n log n) for the remainder sort, O(n) memory.

## Edge cases covered by the tests

- 100.00 / 3 = 33.34 + 33.33 + 33.33
- zero ratios, all-zero ratios (reject)
- JPY (0 decimals), BHD (3 decimals): pass the scale
- input with more decimals than the currency (reject, never silently round)

## Follow-up questions

- Why not divide with HALF_UP and fix the last item? It biases one party systematically and breaks when the last ratio is 0.
- How would you split an FX conversion fee across legs in different currencies?

## How to practise

Delete the body of `MoneyAllocator`, keep the signatures, and make `MoneyAllocatorTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
