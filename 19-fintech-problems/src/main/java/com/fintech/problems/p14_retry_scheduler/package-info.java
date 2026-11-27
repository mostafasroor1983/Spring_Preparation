/**
 * <b>14 Payment retry scheduler</b> (19-fintech-problems, stage: Workflows and operations).
 *
 * <p>Introduces: Min-heap keyed by next due time; runDue pops due items, applies the attempt and reschedules with base x 2^(n-1) capped; FATAL or max attempts go to the dead-letter list..</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: Rewrite PaymentRetryScheduler from empty method bodies; PaymentRetrySchedulerTest green in 30 minutes; answer the follow-ups in problems/14-retry-scheduler/README.md.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 19-fintech-problems/STUDY-ORDER.md.</p>
 */
package com.fintech.problems.p14_retry_scheduler;
