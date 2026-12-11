# 02 REST API: Misconceptions and Advanced Topics

> HTTP semantics, validation, error contracts and idempotency: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "A POST that timed out can just be retried."

**Why it fails.** A timeout tells the client nothing about the server. The payment may have been created, with only the response lost. A blind retry creates a second payment.

```http
POST /api/v1/payments              <- Wrong: retry = possible double charge

POST /api/v1/payments              <- Right: same key on every retry
Idempotency-Key: 7f3c...-client-generated
```

The server stores the key with the result and returns the **same** payment for a repeat.

**Rule.** Every money-creating POST requires an `Idempotency-Key` header. The server deduplicates atomically, here with `computeIfAbsent`, and in module 07 with a persisted, fenced reservation.

**Proven by:** `RestApiIntegrationTest.idempotentCreateReturnsSamePaymentForSameKey`, `RestApiIntegrationTest.differentKeysCreateDifferentPayments`

### M2. "Validation errors are 400, business errors are also 400."

**Why it fails.** The client must decide whether to fix the **request** or change the **situation**. 400 means "this request is malformed: fix the payload". 422 means "well-formed, but the rules say no", for example the same debtor and creditor. Mixing them breaks client retry logic and support dashboards.

```java
throw new ResponseStatusException(BAD_REQUEST, "same account");              // Wrong
throw new BusinessRuleException("SAME_ACCOUNT", "Debtor and creditor ...");    // Right: mapped to 422
```

**Rule.** 400 for shape and syntax, 422 for business rules, 409 for state conflicts, 404 for unknown resources.

**Proven by:** `PaymentControllerWebMvcTest.businessRuleIs422`, `PaymentControllerWebMvcTest.validationErrorsAreAggregatedAsProblemDetail`

### M3. "My `@RestControllerAdvice` with `@ExceptionHandler(Exception.class)` handles everything correctly."

**Why it fails.** There are two separate traps:
1. **Framework errors become 500.** Boot's own `ProblemDetailsExceptionHandler` backs off only when it finds a `ResponseEntityExceptionHandler` bean. A plain advice with a catch-all intercepts framework exceptions (405, 415, missing header) and turns them into 500s.
2. **Header and path-variable constraints become 500.** These are enforced by *method* validation, which throws `ConstraintViolationException` (or `HandlerMethodValidationException`), not `MethodArgumentNotValidException`. Without a handler they fall into the catch-all. This module shipped that bug: a 3-character `Idempotency-Key` returned 500.

```java
@RestControllerAdvice class Handler { @ExceptionHandler(Exception.class) ... }   // Wrong

@RestControllerAdvice
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {           // Right: keeps framework statuses
    @ExceptionHandler(ConstraintViolationException.class) ProblemDetail onConstraintViolation(...) { /* 400 */ }
    @Override protected ResponseEntity<Object> handleHandlerMethodValidationException(...) { /* 400 */ }
}
```

**Rule.** Extend `ResponseEntityExceptionHandler`, and handle both kinds of method validation explicitly.

**Proven by:** `PaymentControllerWebMvcTest.idempotencyKeyOutOfBoundsIs400ValidationErrorNot500`, `PaymentControllerWebMvcTest.missingIdempotencyKeyIs400`

### M4. "Returning the JPA entity from the controller saves code."

**Why it fails.**
- The HTTP contract becomes the database schema: rename a column and you break mobile clients.
- Lazy associations serialise outside the transaction, causing `LazyInitializationException` or N+1 queries.
- Internal fields (flags, hashes, version) leak.
- The service starts depending on web types, an inverted dependency. This module had it: `service` used to import the web DTOs.

```java
public Payment create(@RequestBody Payment entity)                                // Wrong

public ResponseEntity<PaymentResponse> create(@Valid @RequestBody CreatePaymentRequest req) {
    Payment p = paymentService.create(req.toCommand(), key);                     // domain in, domain out
    return ResponseEntity.created(location).body(PaymentResponse.from(p));        // Right: the web layer maps
}
```

**Rule.** DTOs at the edge, domain types in the service, and mapping only in the web layer.

**Proven by:** `PaymentControllerWebMvcTest.createReturns201WithLocation`

### M5. "`double` is fine for amounts; we round when displaying."

**Why it fails.** `0.1 + 0.2 = 0.30000000000000004`. Binary floating point cannot represent most decimal fractions, so errors accumulate in sums and comparisons. JSON parsers in some clients also read numbers as doubles.

```java
record CreatePaymentRequest(double amount)                                            // Wrong
record CreatePaymentRequest(@Positive @Digits(integer = 15, fraction = 4) BigDecimal amount)   // Right: bounded to NUMERIC(19,4)
```

**Rule.** Use `BigDecimal` with bounded `@Digits` matching the column, or integer minor units. Never `double`.

**Proven by:** `PaymentControllerWebMvcTest.tooManyDecimalsRejected`

### M6. "A 500 response should include the exception message so clients can debug."

**Why it fails.** Exception messages contain SQL, class names, hostnames, sometimes credentials (the test uses `"db password is hunter2"`). That helps attackers more than clients.

```java
pd.setDetail(ex.getMessage());                                     // Wrong: leaks internals
pd.setDetail("An unexpected error occurred. Quote the correlationId ...");
pd.setProperty("correlationId", id);                               // Right: the details go to the log only
```

**Rule.** The client gets a stable `type` and a correlation id. The stack trace goes to the logs, findable by that id.

**Proven by:** `PaymentControllerWebMvcTest.unexpectedExceptionHidesDetailsAndReturnsCorrelationId`

---

## Advanced topics made clear

### A1. Two validation pipelines, two exceptions

| What is validated | Triggered by | Exception | Handler |
|---|---|---|---|
| `@RequestBody` DTO fields | `@Valid` on the parameter (argument resolver) | `MethodArgumentNotValidException` | override `handleMethodArgumentNotValid` |
| `@RequestHeader`, `@PathVariable`, `@RequestParam` constraints | `@Validated` class proxy, or Spring 6.1+ built-in method validation | `ConstraintViolationException` / `HandlerMethodValidationException` | `@ExceptionHandler` / override `handleHandlerMethodValidationException` |

If you handle only the first row, the second becomes a 500.

### A2. Idempotency, step by step (in-memory version)

```java
UUID id = idempotencyKeys.computeIfAbsent(key, k -> {   // atomic per key: one winner
    UUID newId = UUID.randomUUID();
    payments.put(newId, ...);                            // the effect happens inside the winner only
    return newId;
});
return payments.get(id);                                 // every caller with that key sees the same payment
```

**Limits of this version, solved in module 07:**
- It does not compare request payloads (the same key with a different amount should be rejected).
- It forgets everything on restart.
- It cannot coordinate several instances.

### A3. RFC 7807 as a contract

Clients branch on **`type`**, a stable URI, never on `detail` text. Extensions such as `errors`, `code` and `correlationId` are fields in the body. Versioning an error contract works like versioning any API: add fields, never repurpose them.

---

## Takeaway

1. Timeouts are ambiguous, so money POSTs need idempotency keys.
2. Use 400 for the payload, 422 for rules, 409 for state. Handle **both** validation pipelines.
3. DTOs at the edge, the domain inside, and the service never imports web types.
4. Use `BigDecimal` with `@Digits` matching the column. Never `double`.
5. A 500 hides details and returns a correlation id.
