/**
 * <b>17 Duplicate payment detection</b> (19-fintech-problems, stage: Workflows and operations).
 *
 * <p>Introduces: Key by debtor+creditor+amount; keep a per-key deque of recent payments in a time window; same normalised reference = DUPLICATE (block), otherwise SUSPECTED (hold for confirmation)..</p>
 * <p>Builds on (code): none. Builds on (concept): p08_velocity_rules (same sliding-window per-key deque as velocity rules).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: Rewrite DuplicatePaymentDetector from empty method bodies; DuplicatePaymentDetectorTest green in 30 minutes; answer the follow-ups in problems/17-duplicate-detection/README.md.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 19-fintech-problems/STUDY-ORDER.md.</p>
 */
package com.fintech.problems.p17_duplicate_detection;
