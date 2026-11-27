# P18: Tiered pricing

**Code:** `src/main/java/com/fintech/problems/p18_tiered_pricing/TieredPricing.java` · **Test:** `src/test/java/com/fintech/problems/p18_tiered_pricing/TieredPricingTest.java`

## Problem

Compute a merchant's monthly fee under marginal and all-units tier models.

## Approach

Marginal: sum each slice x its tier rate. Volume: whole amount x the rate of the tier it falls into. Show the cliff.

## Complexity

O(tiers).

## Edge cases covered by the tests

- exact tier boundaries
- zero volume
- unbounded last tier
- cliffs merchants exploit

## Follow-up questions

- Blended rates for interchange++ pricing?
- How do you version pricing so historic invoices can be recomputed? (effective-dated price plans)

## How to practise

Delete the body of `TieredPricing`, keep the signatures, and make `TieredPricingTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
