# P19: Payment batch file with control totals

**Code:** `src/main/java/com/fintech/problems/p19_batch_file/PaymentBatchFile.java` · **Test:** `src/test/java/com/fintech/problems/p19_batch_file/PaymentBatchFileTest.java`

## Problem

Write and parse a bulk payment file; reject it entirely if anything is wrong.

## Approach

Header/detail/trailer format; parser validates structure, sequence, amount format, IBAN shape and the trailer's count and total; all errors collected with line numbers; all-or-nothing result.

## Complexity

O(lines).

## Edge cases covered by the tests

- tampered amount
- dropped line
- thousands separators
- delimiter inside a field

## Follow-up questions

- Why all-or-nothing? (never half-pay a payroll)
- How do you prevent the same file being processed twice? (file hash + batch id dedup)

## How to practise

Delete the body of `PaymentBatchFile`, keep the signatures, and make `PaymentBatchFileTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
