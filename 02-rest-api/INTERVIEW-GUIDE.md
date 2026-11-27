# 02 REST API: Interview Guide

> HTTP semantics, Bean Validation, RFC 7807 `ProblemDetail` errors, OpenAPI (springdoc 2.7.0), idempotent `POST`, and MockMvc testing.
> Code: `com.fintech.rest` · Run: `mvn -q test -pl 02-rest-api` · Swagger UI: `/swagger-ui.html`

---

## 1. The 60-second pitch

A payments API has to do five things well:

1. **Reject garbage at the edge.** Use Bean Validation on DTOs.
2. **Enforce business invariants in the domain.** Return 422, not 400.
3. **Return machine-readable errors.** Use RFC 7807 with a stable `type` URI.
4. **Make retries safe.** Use an `Idempotency-Key` on `POST`.
5. **Publish its contract.** Use OpenAPI.

Entities never cross the wire. Records are the DTOs, and money is a bounded `BigDecimal`.

---

## 2. Core concepts in depth

### 2.1 The request path through Spring MVC

```
Tomcat -> Filter chain -> DispatcherServlet
  -> HandlerMapping (RequestMappingHandlerMapping finds the @RequestMapping method)
  -> HandlerAdapter -> HandlerMethodArgumentResolvers
       @RequestBody -> HttpMessageConverter (Jackson) -> @Valid -> MethodArgumentNotValidException
       @RequestHeader/@PathVariable -> conversion -> method validation (@Validated) -> ConstraintViolationException*
  -> controller -> return value -> HttpMessageConverter -> response
  exceptions -> HandlerExceptionResolver chain -> @ExceptionHandler in @RestControllerAdvice
```

\* In Spring 6.1+, built-in method validation raises `HandlerMethodValidationException` for controller parameters when the controller is *not* proxied by `@Validated`. With `@Validated` on the class (as here), the AOP proxy raises `ConstraintViolationException`.

### 2.2 Validation layers

| Layer | Tool | Example in this module | Error |
|---|---|---|---|
| Syntax / JSON | Jackson | malformed JSON, `"amount": "abc"` | `HttpMessageNotReadableException` → 400 `malformed-request` |
| Shape | Bean Validation on the DTO | `@Digits(integer=15, fraction=4)`, `@Pattern`, `@Size` | `MethodArgumentNotValidException` → 400 `validation-error` with every field |
| Custom constraint | `@ValidCurrency` + `CurrencyValidator` | ISO 4217 check, case-insensitive | same as above |
| Header | `@RequestHeader @NotBlank @Size(8..128)` | `Idempotency-Key` | missing → 400 (`MissingRequestHeaderException`); out of range → `ConstraintViolationException` → 400 `validation-error` |
| Business rule | service code | debtor == creditor | `BusinessRuleException` → 422 `business-rule-violation` |

**Why `@Digits(integer = 15, fraction = 4)`?** The database column is `NUMERIC(19,4)`. If the API accepts values the column cannot hold, the failure appears deep in the persistence layer as a 500. Validate the same bounds at the edge.

### 2.3 RFC 7807 Problem Details

```json
{
  "type": "https://api.fintech.example/problems/validation-error",
  "title": "Bad Request",
  "status": 400,
  "detail": "Request validation failed",
  "instance": "/api/v1/payments",
  "timestamp": "2026-11-21T10:00:00Z",
  "errors": { "amount": "numeric value out of bounds (<15 digits>.<4 digits> expected)" }
}
```

- **`type`** is the stable contract. Clients branch on it, never on `detail` text.
- **Extensions** (`errors`, `code`, `paymentId`, `correlationId`) go in as properties.
- **500s leak nothing.** The client gets a `correlationId`, and the stack trace goes only to logs (`unexpectedExceptionHidesDetailsAndReturnsCorrelationId`).

**Why `GlobalExceptionHandler extends ResponseEntityExceptionHandler`.** Boot registers its own `ProblemDetailsExceptionHandler` when `spring.mvc.problemdetails.enabled=true`, guarded by `@ConditionalOnMissingBean(ResponseEntityExceptionHandler.class)`. A plain `@ControllerAdvice` does not make Boot back off. Boot's handler then wins for framework exceptions (405, 415, missing header) and returns `type: about:blank`. Extending the base class makes Boot back off, and lets you override `handleMethodArgumentNotValid` and `handleHttpMessageNotReadable`.

### 2.4 Status code discipline

| Code | Meaning | Payment example |
|---|---|---|
| 200 | OK, with a body | GET payment |
| 201 + `Location` | Created | POST payment (`createReturns201WithLocation`) |
| 202 | Accepted for async processing | Payment queued for a PSP |
| 204 | No content | DELETE a draft |
| 400 | Malformed or invalid shape | bad JSON, 5 decimals |
| 401 | Not authenticated | missing or expired token |
| 403 | Authenticated, not allowed | not your account |
| 404 | Not found (or hidden on purpose, instead of 403) | unknown payment id |
| 409 | State conflict | idempotency key reused with a different body, version conflict |
| 412 | Precondition failed | `If-Match` ETag mismatch |
| 422 | Semantically invalid | same debtor and creditor, insufficient funds |
| 429 | Rate limited, with `Retry-After` | too many requests |
| 500 | Our bug | unexpected exception |
| 503 | Temporarily unavailable, with `Retry-After` | load shedding (module 12) |

### 2.5 Idempotency

`POST` is not idempotent by definition. Networks time out, and clients retry. Without protection, one retry is a double payment.

**In this module:** `PaymentService.create` uses `ConcurrentHashMap.computeIfAbsent(idempotencyKey, ...)`. It is atomic per key, so two concurrent retries create one payment (`idempotentCreateReturnsSamePaymentForSameKey`).

**What production adds (module 07, `IdempotencyService`):**
- Persist the key in the same database transaction as the business write.
- Store a **request hash**. The same key with a different body returns 409 or 422 instead of silently returning the old result.
- Store the **response** and replay it byte-for-byte.
- Record an `IN_PROGRESS` state so a concurrent duplicate gets 409 instead of racing.
- Apply a TTL (24 h is typical, as at Stripe), and scope keys per client.

### 2.6 OpenAPI with springdoc

- `OpenApiConfig` defines the `OpenAPI` bean (title, version, servers).
- `@Operation`, `@ApiResponses`, `@Parameter` and `@Schema(example=...)` enrich the generated document.
- `/v3/api-docs` is asserted in `openApiDocumentIsServed`, so docs that fail to generate break the build.
- **Version note.** springdoc 2.7.0, not 2.3.0. Versions before 2.7 call `ControllerAdviceBean(Object)`, which Spring Framework 6.2 removed, so `/v3/api-docs` returned 500.

---

## 3. Code map

| File | Concept | Test |
|---|---|---|
| `p01_validation/ValidCurrency`, `CurrencyValidator` | Custom constraint backed by `java.util.Currency` | validation tests |
| `p02_domain/Payment`, `NewPayment` | Domain model and command, independent of HTTP | (used by every test) |
| `p02_domain/BusinessRuleException`, `PaymentNotFoundException` | Domain errors; the web layer maps them to 422 and 404 | `businessRuleIs422`, `notFoundIs404ProblemDetail` |
| `p03_service/PaymentService` | Atomic in-memory idempotency; sees only domain types | `RestApiIntegrationTest` |
| `p04_web/PaymentController` | `@Validated`, header constraint, 201 + `Location` via `ServletUriComponentsBuilder`, DTO ↔ domain mapping | `PaymentControllerWebMvcTest` |
| `p04_web/CreatePaymentRequest` | Record DTO, `@Digits`, `@Pattern`, `@ValidCurrency`, `toCommand()` | `validationErrorsAreAggregatedAsProblemDetail`, `tooManyDecimalsRejected` |
| `p04_web/PaymentResponse` | Output DTO, `from(Payment)` | `createReturns201WithLocation` |
| `p04_web/GlobalExceptionHandler` | ProblemDetail, stable types, no leakage, method-validation handlers | `malformedJsonIs400`, `idempotencyKeyOutOfBoundsIs400ValidationErrorNot500` |
| `p05_openapi/OpenApiConfig` | springdoc | `openApiDocumentIsServed` |

### Test pyramid used

- **`@WebMvcTest(PaymentController.class)`.** Loads only the MVC infrastructure plus this controller. `PaymentService` is a `@MockBean`. Tests run in milliseconds, and they test status codes, JSON shape and validation.
- **`@SpringBootTest` + `@AutoConfigureMockMvc`.** Loads the real service. It tests idempotency end to end and the generated OpenAPI document.

---

## 4. Pitfalls

1. **Returning entities.** Lazy-loading exceptions during serialisation, accidental exposure of fields (password hash, internal flags), and the DB schema becomes the API contract.
2. **`double` amounts.** `0.1 + 0.2 != 0.3`. Also, Jackson can turn a large `BigDecimal` into scientific notation (`1E+3`). Set `spring.jackson.generator.write-bigdecimal-as-plain=true`, or serialise money as a string.
3. **Validation only in the DTO.** Batch jobs or Kafka consumers bypass the controller, so invariants must also live in the domain.
4. **Catch-all handler that swallows framework errors.** A 405 becomes a 500. Extending `ResponseEntityExceptionHandler` keeps the correct codes.
   - **No handler for method validation.** Constraints on headers and path variables raise `ConstraintViolationException` (with `@Validated` on the class) or `HandlerMethodValidationException` (Spring 6.1+ built-in). This module originally handled neither, so a 3-character `Idempotency-Key` returned a 500 and logged an ERROR (`idempotencyKeyOutOfBoundsIs400ValidationErrorNot500`).
5. **Error messages with internals.** SQL, class names and stack traces help attackers.
6. **Idempotency key without a payload check.** The client reuses a key for a different payment and silently gets the old one.
7. **Unbounded list endpoints.** Use pagination with a capped max page size, or cursor pagination for append-heavy tables.

---

## 5. Interview Q&A

### Fundamentals

**Q1. What makes an API RESTful?**
- Resources identified by URIs, and a uniform interface (HTTP methods with defined semantics).
- Stateless requests, cacheable responses, and representations (JSON).
- Hypermedia (HATEOAS) is the strict level 3 of the Richardson model. Most "REST" APIs stop at level 2 (resources plus verbs).

**Q2. Which HTTP methods are safe, and which are idempotent?**
- **Safe:** GET, HEAD, OPTIONS. They do not change state.
- **Idempotent:** the safe methods plus PUT and DELETE. Repeating them has the same effect as doing them once.
- **Neither:** POST and PATCH (PATCH can be made idempotent).

**Q3. `@Valid` vs `@Validated`?**
`@Valid` (Jakarta) triggers validation and cascades into nested objects and collections. `@Validated` (Spring) supports validation groups. On a class, it creates an AOP proxy that validates method parameters such as `@RequestHeader` and `@PathVariable` constraints.

**Q4. `MethodArgumentNotValidException` vs `ConstraintViolationException`?**
The first comes from `@Valid @RequestBody` binding and carries a `BindingResult` with `FieldError`s. The second comes from method validation and carries `ConstraintViolation`s with property paths. You need handlers for both. Since 6.1, also handle `HandlerMethodValidationException`.

**Q5. 400 vs 422?**
400 means the request is malformed or breaks shape rules, so the client should fix the payload. 422 means the request is well-formed but violates a business rule, so the client should change the state or the request intent. Clients and support dashboards rely on the distinction.

**Q6. Why 201 with a `Location` header?**
It tells the client the new resource's URI, so it never has to construct URLs. `ServletUriComponentsBuilder.fromCurrentRequest()` respects the host and context path, and `X-Forwarded-*` headers when `server.forward-headers-strategy` is set.

### Intermediate

**Q7. How do you write a custom constraint?**
1. Write an annotation with `@Constraint(validatedBy = CurrencyValidator.class)` and the `message`, `groups` and `payload` attributes.
2. Write a class implementing `ConstraintValidator<ValidCurrency, String>`.
3. Return `true` for `null`, so it composes with `@NotNull`.

`CurrencyValidator` uppercases the input and calls `Currency.getInstance`.

**Q8. How do you version a REST API?**
- **URI versioning** (`/api/v1`): explicit, easy to route and cache.
- **Header or media-type versioning** (`Accept: application/vnd.fintech.v2+json`): purer, but harder to debug.
- Whatever the scheme, prefer evolution over versions: add optional fields, never rename or repurpose them, and keep readers tolerant.
- Deprecate with the `Deprecation` and `Sunset` headers.

**Q9. How do you implement optimistic concurrency over HTTP?**
1. Return an `ETag` (the entity `@Version` or a hash).
2. The client sends `If-Match`.
3. On mismatch, return 412 Precondition Failed. This avoids lost updates when two operators edit the same beneficiary.

**Q10. Cursor vs offset pagination?**
- **Offset** (`?page=50&size=20`) is simple. It gets slow at large offsets and skips or duplicates rows under inserts.
- **Cursor or keyset** (`?after=2026-11-21T10:00Z_9f3a`) uses `WHERE (created_at, id) > (?, ?) ORDER BY created_at, id LIMIT n`. It is stable and index-friendly, which is the right choice for transaction history.

**Q11. How should money be represented in JSON?**
Either a decimal number with fixed scale plus an ISO 4217 currency, or a string (`"125.50"`) to avoid float parsing in JavaScript clients. Some APIs use integer minor units (`12550` plus `"USD"`), but then they must handle currencies with 0 or 3 decimals (JPY, BHD). Never use a bare float.

**Q12. What does `@WebMvcTest` load and not load?**
It loads `@Controller`, `@ControllerAdvice`, `@JsonComponent`, `Converter`, `Filter`, `WebMvcConfigurer` and `HandlerMethodArgumentResolver`. It does not load `@Service`, `@Repository` or general `@Component`s. Mock those with `@MockBean`. Each distinct set of mocks creates a new cached context, so keep the sets consistent across tests.

### Senior

**Q13. Design an idempotency layer for a payments API.**
1. Header `Idempotency-Key`, scoped by client id.
2. Table `(client_id, key)` primary key, holding `request_hash`, `status` (`IN_PROGRESS`, `COMPLETED`), `response_code`, `response_body`, `created_at` and `expires_at`.
3. On request, `INSERT ... ON CONFLICT DO NOTHING`.
   - **Inserted:** process, store the response in the same transaction, commit.
   - **Conflict and COMPLETED:** if the hash matches, replay the response; otherwise return 422.
   - **Conflict and IN_PROGRESS:** return 409 with `Retry-After`.
4. Sweep expired keys.
5. Downstream PSP calls get their own idempotency key derived from ours.

Module 07 implements this.

**Q14. How do you evolve a contract used by mobile apps you cannot force-upgrade?**
- Make only additive changes, and keep readers tolerant on both sides.
- Use feature flags per client version (`User-Agent` or `X-App-Version`) and a BFF per client (module 13).
- Run consumer-driven contract tests in CI.
- Keep a deprecation policy with telemetry on old fields, and remove them only when usage reaches zero.

**Q15. Design-first or code-first OpenAPI?**
- **Code-first** (this module): docs never drift from the code, and it is fast for internal APIs.
- **Design-first**: the contract is reviewed before code, consumers can mock early, and you can generate server stubs and clients. That suits public or partner APIs. Either way, lint the spec (Spectral) and check breaking changes in CI (`openapi-diff`).

**Q16. How do you protect an API from abuse at the HTTP layer?**
- Rate limiting per client (token bucket, module 11, or at the gateway).
- Request size limits (`server.tomcat.max-http-form-post-size`, plus a body size limit at the gateway).
- Timeouts, and validation of every field length.
- Reject unknown JSON fields for strict contracts (`FAIL_ON_UNKNOWN_PROPERTIES`), or ignore them for tolerant ones. That is a deliberate choice.
- Authentication, plus authorisation on every object (module 03).

### Scenario

**Q17. A client says "I got a 500 and my payment went through." What do you do?**
1. Search logs by their `correlationId`.
2. If the write committed but the response failed, it was a timeout or a serialisation error after commit. The idempotency key lets the client retry safely and get the original 201.
3. The real fix is to make sure no code after commit can fail the response, and to have the idempotent replay path ready.

**Q18. Product wants `GET /payments?status=...` to return 2 million rows for a report. Answer?**
Never return that synchronously. Offer cursor pagination for UIs. For reports, offer an async export: `POST /exports` returns 202 with an export id, a job writes CSV to object storage, and the client downloads it from a pre-signed URL.

**Q19. Your `@ControllerAdvice` returns 500 for `HttpRequestMethodNotSupportedException`. Why?**
Most likely a catch-all `@ExceptionHandler(Exception.class)` in an advice that does not extend `ResponseEntityExceptionHandler`. Spring's dedicated handling never runs. Extend the base class, or add explicit handlers. This module had that bug during development.

---

## 6. Hands-on drills

1. Send `amount: 12.34567` and inspect the `errors` map.
2. Add a payload-hash check to `PaymentService` so that the same key with a different amount returns 409. Add a test.
3. Add `If-Match` / `ETag` support to `GET` and a new `PATCH` endpoint.
4. Remove `extends ResponseEntityExceptionHandler` and run `missingIdempotencyKeyIs400`. Observe the `type` change.
