# P04: Interest with day-count conventions

**Code:** `src/main/java/com/fintech/problems/p04_interest_accrual/InterestCalculator.java` · **Test:** `src/test/java/com/fintech/problems/p04_interest_accrual/InterestCalculatorTest.java`

## Problem

Compute interest for a period under ACT/365, ACT/360 and 30/360, and with daily compounding.

## Approach

Count days by convention, multiply principal x rate x days / basis in DECIMAL128, round once at the end. Daily compounding: principal x (1 + r/basis)^n.

## Complexity

O(1) (pow is O(log n)).

## Edge cases covered by the tests

- leap years under ACT/365
- month ends under 30/360 (31st treated as 30th)
- zero-length periods
- rounding: accrue unrounded daily, post rounded monthly

## Follow-up questions

- Why do money markets use ACT/360? (yields more interest for the lender)
- How do you accrue interest daily for millions of accounts? (batch, tiered balances, store unrounded accrual)

## How to practise

Delete the body of `InterestCalculator`, keep the signatures, and make `InterestCalculatorTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
