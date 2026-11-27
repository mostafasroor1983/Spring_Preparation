/**
 * <b>05 Idempotency keys</b> (07-transaction-integrity, stage: Core).
 *
 * <p>Introduces: reserve/execute/complete, request hash, owner-token fencing, stale takeover, in-doubt safety.</p>
 * <p>Builds on (code): p01_support, p03_ledger. Builds on (concept): none.</p>
 * <p>Used by: p06_effects, p07_twopc.</p>
 * <p>Checkpoint: IdempotencyTest green; walk through a crash after reserve and an in-doubt commit.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 07-transaction-integrity/STUDY-ORDER.md.</p>
 */
package com.fintech.integrity.p05_idempotency;
