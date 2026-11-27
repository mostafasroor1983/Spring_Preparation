/**
 * <b>01 Resilient PSP calls</b> (12-resilience, stage: Core).
 *
 * <p>Introduces: timeouts, retry with backoff, circuit breaker, bulkhead, time limiter, honest fallbacks, aspect order.</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: p02_shedding.</p>
 * <p>Checkpoint: ResilientPaymentServiceSpringTest and CircuitBreakerBulkheadTimeoutTest green; explain fallback-on-outermost-annotation.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 12-resilience/STUDY-ORDER.md.</p>
 */
package com.fintech.resilience.p01_psp;
