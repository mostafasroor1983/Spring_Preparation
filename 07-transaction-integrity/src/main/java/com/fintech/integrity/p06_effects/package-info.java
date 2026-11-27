/**
 * <b>06 Exactly-once effects</b> (07-transaction-integrity, stage: Advanced).
 *
 * <p>Introduces: processed-message table in the same transaction as the effect.</p>
 * <p>Builds on (code): p01_support, p03_ledger. Builds on (concept): p05_idempotency (the same 'record it with the effect' idea, applied to messages).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: ExactlyOnceEffectsTest green; explain effectively-once vs exactly-once delivery.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 07-transaction-integrity/STUDY-ORDER.md.</p>
 */
package com.fintech.integrity.p06_effects;
