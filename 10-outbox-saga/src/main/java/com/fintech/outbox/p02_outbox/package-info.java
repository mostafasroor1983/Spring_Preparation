/**
 * <b>02 Transactional outbox and polling relay</b> (10-outbox-saga, stage: Foundations).
 *
 * <p>Introduces: dual-write problem, outbox table, relay in seq order.</p>
 * <p>Builds on (code): p01_broker. Builds on (concept): none.</p>
 * <p>Used by: p03_domain, p04_cdc, p05_inbox.</p>
 * <p>Checkpoint: relayPublishesInSequenceOrderAndMarksRows green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 10-outbox-saga/STUDY-ORDER.md.</p>
 */
package com.fintech.outbox.p02_outbox;
