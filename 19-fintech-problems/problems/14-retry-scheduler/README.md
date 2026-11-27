# P14: Payment retry scheduler

**Code:** `src/main/java/com/fintech/problems/p14_retry_scheduler/PaymentRetryScheduler.java` · **Test:** `src/test/java/com/fintech/problems/p14_retry_scheduler/PaymentRetrySchedulerTest.java`

## Problem

Retry failed submissions with exponential backoff, a cap, and a dead-letter queue.

## Approach

Min-heap keyed by next due time; runDue pops due items, applies the attempt and reschedules with base x 2^(n-1) capped; FATAL or max attempts go to the dead-letter list. Scheduling is idempotent per payment id.

## Complexity

O(log n) per schedule/attempt.

## Edge cases covered by the tests

- exceptions from the handler
- do not retry declines (FATAL)
- overflow in 2^n
- jitter in production

## Follow-up questions

- Where do you persist the schedule so restarts do not lose retries? (DB table + SKIP LOCKED, module 06)
- How do you make the retried call itself idempotent? (idempotency key to the PSP)

## How to practise

Delete the body of `PaymentRetryScheduler`, keep the signatures, and make `PaymentRetrySchedulerTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
