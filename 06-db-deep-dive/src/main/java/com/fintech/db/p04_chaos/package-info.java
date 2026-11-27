/**
 * <b>04 Failure injection at the DataSource</b> (06-db-deep-dive, stage: Advanced).
 *
 * <p>Introduces: DelegatingDataSource faults, in-doubt commits.</p>
 * <p>Builds on (code): none. Builds on (concept): p03_service (breaks the transactions those services run).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: failureInjection_connectionUnavailableAndCommitFailureLeaveNoPartialWrites green; explain why an in-doubt commit needs an idempotency key.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 06-db-deep-dive/STUDY-ORDER.md.</p>
 */
package com.fintech.db.p04_chaos;
