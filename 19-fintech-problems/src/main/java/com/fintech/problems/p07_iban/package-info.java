/**
 * <b>07 IBAN validation</b> (19-fintech-problems, stage: Validation and rules).
 *
 * <p>Introduces: Normalise, check country length, move the first 4 chars to the end, map letters A=10..Z=35 and compute mod 97 piecewise (no BigInteger); valid iff remainder is 1..</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: p19_batch_file.</p>
 * <p>Checkpoint: Rewrite Iban from empty method bodies; IbanTest green in 30 minutes; answer the follow-ups in problems/07-iban/README.md.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 19-fintech-problems/STUDY-ORDER.md.</p>
 */
package com.fintech.problems.p07_iban;
