/**
 * <b>03 Idempotent application service</b> (02-rest-api, stage: Core).
 *
 * <p>Introduces: idempotency key with atomic computeIfAbsent, business rule enforcement.</p>
 * <p>Builds on (code): p02_domain. Builds on (concept): none.</p>
 * <p>Used by: p04_web.</p>
 * <p>Checkpoint: idempotentCreateReturnsSamePaymentForSameKey green; explain what the persistent version (module 07) adds.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 02-rest-api/STUDY-ORDER.md.</p>
 */
package com.fintech.rest.p03_service;
