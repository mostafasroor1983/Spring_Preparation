/**
 * <b>03 Concurrency scenarios: isolation, locking, queues, deadlocks</b> (06-db-deep-dive, stage: Core).
 *
 * <p>Introduces: HikariCP exhaustion, REQUIRES_NEW cost, anomalies, retries outside the transaction, ordered locking.</p>
 * <p>Builds on (code): p01_domain, p02_repo. Builds on (concept): none.</p>
 * <p>Used by: p04_chaos.</p>
 * <p>Checkpoint: H2DbDeepDiveTest green (and PostgresDbDeepDiveTest with Docker); size a pool with Little's law.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 06-db-deep-dive/STUDY-ORDER.md.</p>
 */
package com.fintech.db.p03_service;
