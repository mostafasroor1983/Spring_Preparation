/**
 * <b>03 Atomic balance update + ledger insert</b> (05-jpa-ledger, stage: Core).
 *
 * <p>Introduces: one transaction for update and append, reconciliation check.</p>
 * <p>Builds on (code): p01_domain, p02_repo. Builds on (concept): none.</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: LedgerJpaTest green; explain why the unique (account_id, reference) constraint is an idempotency guard.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 05-jpa-ledger/STUDY-ORDER.md.</p>
 */
package com.fintech.jpa.p03_service;
