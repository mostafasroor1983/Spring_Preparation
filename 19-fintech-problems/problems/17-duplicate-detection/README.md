# P17: Duplicate payment detection

**Code:** `src/main/java/com/fintech/problems/p17_duplicate_detection/DuplicatePaymentDetector.java` · **Test:** `src/test/java/com/fintech/problems/p17_duplicate_detection/DuplicatePaymentDetectorTest.java`

## Problem

Catch accidental duplicates that slipped past idempotency keys.

## Approach

Key by debtor+creditor+amount; keep a per-key deque of recent payments in a time window; same normalised reference = DUPLICATE (block), otherwise SUSPECTED (hold for confirmation).

## Complexity

O(1) amortised per payment.

## Edge cases covered by the tests

- reference formatting
- amount scale (10.0 vs 10.00)
- legitimate recurring payments outside the window
- memory: evict old keys

## Follow-up questions

- Why not just reject same amount? (genuine repeated invoices)
- How do you tune the window? (data: historical duplicate intervals)

## How to practise

Delete the body of `DuplicatePaymentDetector`, keep the signatures, and make `DuplicatePaymentDetectorTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
