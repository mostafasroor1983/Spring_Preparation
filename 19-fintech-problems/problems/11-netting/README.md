# P11: Multilateral netting

**Code:** `src/main/java/com/fintech/problems/p11_netting/Netting.java` · **Test:** `src/test/java/com/fintech/problems/p11_netting/NettingTest.java`

## Problem

Reduce a set of gross obligations between participants to the fewest settlement transfers.

## Approach

Net position per participant (sum is zero), then greedily match the largest payer with the largest receiver using two heaps. At most n-1 transfers; positions preserved.

## Complexity

O(m + n log n).

## Edge cases covered by the tests

- circular debts net to zero
- participants with zero net drop out
- amounts must be positive
- greedy is not always the minimum COUNT (NP-hard), but always <= n-1

## Follow-up questions

- Bilateral vs multilateral netting and settlement risk
- What happens if a participant defaults before settlement? (unwind, collateral)

## How to practise

Delete the body of `Netting`, keep the signatures, and make `NettingTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
