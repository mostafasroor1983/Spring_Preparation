/**
 * <b>04 CDC alternative (Debezium envelope)</b> (10-outbox-saga, stage: Core).
 *
 * <p>Introduces: log-based publishing, outbox event router.</p>
 * <p>Builds on (code): p01_broker. Builds on (concept): p02_outbox (replaces the polling relay).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: cdcEnvelopeFromDebeziumIsRoutedLikeTheRelayWould green; compare relay vs CDC.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 10-outbox-saga/STUDY-ORDER.md.</p>
 */
package com.fintech.outbox.p04_cdc;
