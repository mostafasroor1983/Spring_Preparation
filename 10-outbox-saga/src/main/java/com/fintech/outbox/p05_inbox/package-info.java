/**
 * <b>05 Inbox de-duplication</b> (10-outbox-saga, stage: Core).
 *
 * <p>Introduces: processed-message table per consumer, effect + dedup in one transaction.</p>
 * <p>Builds on (code): p01_broker. Builds on (concept): p02_outbox (the relay is at-least-once, so consumers must de-duplicate).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: both relay-crash and broker-redelivery failure-injection tests green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 10-outbox-saga/STUDY-ORDER.md.</p>
 */
package com.fintech.outbox.p05_inbox;
