/**
 * <b>01 Shared persistence support</b> (07-transaction-integrity, stage: Foundations).
 *
 * <p>Introduces: duplicate-key detection across Spring and Hibernate exception types.</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: p05_idempotency, p06_effects.</p>
 * <p>Checkpoint: Explain why em.flush() throws Hibernate's ConstraintViolationException, not Spring's.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 07-transaction-integrity/STUDY-ORDER.md.</p>
 */
package com.fintech.integrity.p01_support;
