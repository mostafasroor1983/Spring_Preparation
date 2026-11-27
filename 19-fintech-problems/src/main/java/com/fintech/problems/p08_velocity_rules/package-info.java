/**
 * <b>08 Fraud velocity rule</b> (19-fintech-problems, stage: Validation and rules).
 *
 * <p>Introduces: Per card, a deque of (time, amount) and a running total; evict expired events on each check; only approved attempts consume budget..</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: p17_duplicate_detection.</p>
 * <p>Checkpoint: Rewrite VelocityChecker from empty method bodies; VelocityCheckerTest green in 30 minutes; answer the follow-ups in problems/08-velocity-rules/README.md.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 19-fintech-problems/STUDY-ORDER.md.</p>
 */
package com.fintech.problems.p08_velocity_rules;
