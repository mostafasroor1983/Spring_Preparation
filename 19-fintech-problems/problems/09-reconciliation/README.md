# P09: Bank statement reconciliation

**Code:** `src/main/java/com/fintech/problems/p09_reconciliation/StatementReconciler.java` · **Test:** `src/test/java/com/fintech/problems/p09_reconciliation/StatementReconcilerTest.java`

## Problem

Match internal ledger entries with bank statement lines and report breaks.

## Approach

Pass 1: hash join on normalised reference; same reference with a different amount is an AMOUNT_MISMATCH. Pass 2: unreferenced items matched on amount within a date tolerance, closest date first, one-to-one. The rest are exceptions.

## Complexity

O(n + m) hashing plus small candidate lists.

## Edge cases covered by the tests

- fees deducted by the bank
- reference formatting differences
- duplicate amounts on the same day
- one bank line must never satisfy two ledger lines

## Follow-up questions

- Many-to-one matches (one bank credit for 50 card payouts)?
- How do you make it incremental and idempotent for daily runs?

## How to practise

Delete the body of `StatementReconciler`, keep the signatures, and make `StatementReconcilerTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
