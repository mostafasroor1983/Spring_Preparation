# P05: Loan amortization schedule

**Code:** `src/main/java/com/fintech/problems/p05_amortization/AmortizationSchedule.java` · **Test:** `src/test/java/com/fintech/problems/p05_amortization/AmortizationScheduleTest.java`

## Problem

Produce a monthly annuity schedule where every row is in cents and the loan ends at exactly zero.

## Approach

Payment = P x r / (1 - (1 + r)^-n). Each month: interest = balance x r rounded to cents, principal = payment - interest. The final payment is balance + interest so rounding drift is absorbed.

## Complexity

O(n) for n periods.

## Edge cases covered by the tests

- zero interest rate
- single-period loan
- final payment differs by cents
- prepayments (recalculate payment or shorten term)

## Follow-up questions

- How do you handle a missed payment? (arrears, penalty interest)
- APR vs nominal rate?

## How to practise

Delete the body of `AmortizationSchedule`, keep the signatures, and make `AmortizationScheduleTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
