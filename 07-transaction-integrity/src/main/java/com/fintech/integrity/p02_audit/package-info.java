/**
 * <b>02 Hash-chained audit trail</b> (07-transaction-integrity, stage: Foundations).
 *
 * <p>Introduces: SHA-256 chain, MANDATORY propagation, chain-head lock, unique prev_hash.</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: p03_ledger.</p>
 * <p>Checkpoint: auditChainVerifiesAndDetectsTampering and failureInjection_concurrentPostingsNeverForkTheChain green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 07-transaction-integrity/STUDY-ORDER.md.</p>
 */
package com.fintech.integrity.p02_audit;
