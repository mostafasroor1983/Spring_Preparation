/**
 * <b>15 Chargeback lifecycle</b> (19-fintech-problems, stage: Workflows and operations).
 *
 * <p>Introduces: Explicit transition table (EnumMap of allowed targets), guarded moves that throw on illegal transitions, a scheduled expiry that auto-accepts after the response window, provisional merchant debit reversed only on WON..</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: Rewrite Chargeback from empty method bodies; ChargebackTest green in 30 minutes; answer the follow-ups in problems/15-chargeback-state-machine/README.md.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 19-fintech-problems/STUDY-ORDER.md.</p>
 */
package com.fintech.problems.p15_chargeback_state_machine;
