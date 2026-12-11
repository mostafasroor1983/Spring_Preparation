# 02 REST: validation, RFC 7807 errors, OpenAPI

**Package:** `com.fintech.rest` · **Run:** `mvn -q test -pl 02-rest-api` · Swagger UI at `/swagger-ui.html` when running `RestApiApplication`.

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

## What is in here

| Piece | Demonstrates |
|---|---|
| `p02_domain/*` | `Payment`, `NewPayment` and the domain exceptions: the service sees only these, never HTTP DTOs (`p04_web` maps both ways). |
| `p04_web/PaymentController` | `@Valid @RequestBody` DTO, validated `Idempotency-Key` header, `201 Created` + `Location`, OpenAPI annotations. |
| `p04_web/*` | Records as DTOs, `@Digits(integer=15, fraction=4)` so the DB `NUMERIC(19,4)` can never overflow, custom `@ValidCurrency`. |
| `p04_web/GlobalExceptionHandler` | `@RestControllerAdvice` returning `ProblemDetail` (RFC 7807) with stable `type` URIs, aggregated field errors, 500 without leakage + correlation id. |
| `p05_openapi/OpenApiConfig` | springdoc 2.7.0 `OpenAPI` bean (2.3.0 breaks under Spring 6.2, see CLAUDE.md); `/v3/api-docs` asserted in tests. |
| Tests | `@WebMvcTest` slice with `@MockBean` service; `@SpringBootTest` + `MockMvc` for idempotency and the generated OpenAPI document. |

## Design rules applied

- **DTOs only.** Entities never cross the HTTP boundary (lazy-loading surprises, accidental field exposure, coupled schema evolution).
- **Validate at the edge, enforce in the domain.** Bean Validation rejects garbage early; invariants (same-account transfer) are enforced in the service and mapped to `422`.
- **Status codes:** 400 syntactic/validation, 401/403 auth, 404 resource, 409 state conflict, 422 business rule, 429 rate limit, 500 bug.
- **Idempotency.** `POST` is not idempotent by HTTP semantics; a client-supplied `Idempotency-Key` header makes it safe to retry. Persisted version with TTL and payload hash lives in module 07.
- **`BigDecimal` on the wire.** Jackson serialises `BigDecimal` as a JSON number; set `spring.jackson.generator.write-bigdecimal-as-plain=true` if you need to avoid scientific notation. Never accept `double`.

## Trade-offs

| Choice | Pro | Con |
|---|---|---|
| ProblemDetail vs custom error envelope | Standard, tooling support, Spring handles framework errors too (`spring.mvc.problemdetails.enabled`) | Clients must parse `application/problem+json`; migration cost if you had a bespoke format |
| springdoc annotations in controllers | Docs live next to code, always in sync | Controller noise; alternative is a design-first OpenAPI YAML + contract tests (module 13) |
| `@WebMvcTest` + `@MockBean` | Millisecond tests of HTTP semantics | Each new `@MockBean` set creates a new cached context; keep them consistent |

## Interview Q&A

**Q: `@Valid` vs `@Validated`?**
`@Valid` is JSR-380 and cascades into nested objects. `@Validated` is Spring's, supports validation groups and, when placed on a class, enables method-level validation of `@RequestParam`/`@RequestHeader`/`@PathVariable` via an AOP proxy (which is why the header constraint works here).

**Q: Why return `422` for a business rule and `400` for validation?**
400 means the request itself is malformed or fails syntactic/shape rules. 422 means it is well-formed but cannot be processed (semantic). Separating them lets clients know whether to fix the payload or the state.

**Q: How do you version an API?**
URI versioning (`/api/v1`) is explicit and cache-friendly; header/media-type versioning is cleaner but harder to test with curl. Avoid breaking changes: add fields, never repurpose them; tolerant readers.

**Q: PUT vs PATCH vs POST for a payment?**
Payments are created (`POST`) because the server assigns the id; make it safe with an idempotency key. `PUT` is idempotent by definition and suits client-chosen ids. `PATCH` for partial updates; prefer JSON Merge Patch for simplicity.

**Q: How does `MethodArgumentNotValidException` differ from `ConstraintViolationException`?**
The first comes from `@Valid` on a `@RequestBody`/model attribute (binding). The second comes from method validation (`@Validated` class + constraints on params). Both need handlers.

**Q: Where does `ResponseEntityExceptionHandler` fit?**
Extend it to override Spring's default handling (415, 405, 404...) while keeping ProblemDetail output. Boot 3 turns `ProblemDetail` on for framework errors with `spring.mvc.problemdetails.enabled=true`.

**Q: What about pagination and large responses?**
`Pageable` + `Page<T>` or cursor-based pagination (stable under inserts); never return unbounded lists; set `spring.data.web.pageable.max-page-size`.
