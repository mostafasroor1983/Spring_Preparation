/**
 * <b>03 Double-entry ledger</b> (07-transaction-integrity, stage: Core).
 *
 * <p>Introduces: journals that balance, normal sides, ordered pessimistic locking, immutable postings.</p>
 * <p>Builds on (code): p02_audit. Builds on (concept): none.</p>
 * <p>Used by: p04_reconciliation, p05_idempotency, p06_effects, p07_twopc.</p>
 * <p>Checkpoint: DoubleEntryLedgerTest green; post a transfer-with-fee journal on paper.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 07-transaction-integrity/STUDY-ORDER.md.</p>
 */
package com.fintech.integrity.p03_ledger;
