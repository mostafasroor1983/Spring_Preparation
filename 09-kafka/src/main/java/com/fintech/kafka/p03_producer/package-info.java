/**
 * <b>03 Keyed publishing and ordering</b> (09-kafka, stage: Core).
 *
 * <p>Introduces: partitioner, per-key ordering, send futures.</p>
 * <p>Builds on (code): p01_model. Builds on (concept): p02_config (uses the idempotent KafkaTemplate).</p>
 * <p>Used by: p05_transactions.</p>
 * <p>Checkpoint: sameKeyAlwaysLandsOnTheSamePartitionAndIsConsumedInOrder green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 09-kafka/STUDY-ORDER.md.</p>
 */
package com.fintech.kafka.p03_producer;
