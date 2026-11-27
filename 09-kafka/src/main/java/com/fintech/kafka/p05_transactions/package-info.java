/**
 * <b>05 Kafka transactions</b> (09-kafka, stage: Advanced).
 *
 * <p>Introduces: executeInTransaction, aborted writes invisible to read_committed.</p>
 * <p>Builds on (code): p01_model. Builds on (concept): p02_config (transactional producer factory); p03_producer (plain publishing first).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: failureInjection_abortedTransactionIsInvisibleToReadCommittedConsumers green; explain why this is not DB+Kafka atomicity.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 09-kafka/STUDY-ORDER.md.</p>
 */
package com.fintech.kafka.p05_transactions;
