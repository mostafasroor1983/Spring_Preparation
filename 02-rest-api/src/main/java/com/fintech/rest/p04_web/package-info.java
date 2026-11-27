/**
 * <b>04 HTTP API: DTOs, status codes, RFC 7807</b> (02-rest-api, stage: Core).
 *
 * <p>Introduces: @Valid/@Validated, DTO mapping, ProblemDetail, ResponseEntityExceptionHandler, 201 + Location.</p>
 * <p>Builds on (code): p01_validation, p02_domain, p03_service. Builds on (concept): p01_validation (DTO fields use @ValidCurrency).</p>
 * <p>Used by: p05_openapi.</p>
 * <p>Checkpoint: PaymentControllerWebMvcTest green; map 400 vs 422 vs 409 without notes.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 02-rest-api/STUDY-ORDER.md.</p>
 */
package com.fintech.rest.p04_web;
