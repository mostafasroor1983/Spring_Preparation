/**
 * <b>04 Consumers, retries and dead letters</b> (09-kafka, stage: Core).
 *
 * <p>Introduces: @KafkaListener, blocking retries, poison pills.</p>
 * <p>Builds on (code): p01_model. Builds on (concept): p02_config (retry and DLT behaviour comes from the container factory).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: PaymentConsumerUnitTest and the poison-pill DLT test green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 09-kafka/STUDY-ORDER.md.</p>
 */
package com.fintech.kafka.p04_consumer;
