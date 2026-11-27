/**
 * <b>02.02 Declarative client (OpenFeign)</b> (13-microservice-patterns, stage: Core).
 *
 * <p>Introduces: @FeignClient, load balancing, error decoder, timeouts.</p>
 * <p>Builds on (code): none. Builds on (concept): p01_ledger (the provider it calls by logical name).</p>
 * <p>Used by: p02_payments.p04_bff, p02_payments.p05_strangler, p03_sidecar.</p>
 * <p>Checkpoint: feignResolvesLogicalServiceNameAndDecodesBigDecimalMoney green; PaymentsConsumerContractTest green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 13-microservice-patterns/STUDY-ORDER.md.</p>
 */
package com.fintech.microservices.p02_payments.p02_client;
