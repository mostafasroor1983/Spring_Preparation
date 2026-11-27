/**
 * <b>19 Payment batch file with control totals</b> (19-fintech-problems, stage: Workflows and operations).
 *
 * <p>Introduces: Header/detail/trailer format; parser validates structure, sequence, amount format, IBAN shape and the trailer's count and total; all errors collected with line numbers; all-or-nothing result..</p>
 * <p>Builds on (code): none. Builds on (concept): p07_iban (batch details carry IBANs validated as in P07).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: Rewrite PaymentBatchFile from empty method bodies; PaymentBatchFileTest green in 30 minutes; answer the follow-ups in problems/19-batch-file/README.md.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 19-fintech-problems/STUDY-ORDER.md.</p>
 */
package com.fintech.problems.p19_batch_file;
