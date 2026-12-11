# 12 Resilience: Misconceptions and Advanced Topics

> Timeouts, retries, circuit breakers, bulkheads, load shedding and fallbacks: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "The HTTP client has sensible default timeouts."

**Why it fails.** Many defaults are **infinite** (`HttpURLConnection`) or very long (60 s for Feign reads). One slow dependency then holds every request thread, your service stops responding, and its callers' threads fill up in turn: a cascading failure.

```java
RestClient.create(url)                                                          // Wrong: hangs with the server
var f = new SimpleClientHttpRequestFactory();
f.setConnectTimeout(Duration.ofMillis(200)); f.setReadTimeout(Duration.ofMillis(300));
RestClient.builder().requestFactory(f).baseUrl(url).build();                    // Right: bounded
```

**Rule.** Every remote call gets a connect timeout and a read timeout, set just above the dependency's p99 and inside your own SLO budget.

**Proven by:** `HttpTimeoutTest.readTimeoutFailsFastInsteadOfHangingForTheServer`, `HttpTimeoutTest.connectTimeoutAgainstBlackholedAddress`

### M2. "Retrying makes calls more reliable."

**Why it fails.**
- Retrying a **decline** or a 400 can never succeed.
- Retrying a non-idempotent POST can charge twice.
- Retries at three layers × 3 attempts multiply load **27×** during an outage.
- Identical retry intervals synchronise thousands of clients into waves.

```java
retry everything, fixed 1 s                                                     // Wrong
retry-exceptions: [PspUnavailableException, TimeoutException]                   // Right: transient only
ignore-exceptions: [PspDeclinedException]                                       // business outcomes are final
exponential backoff + jitter, max-attempts: 3, one layer only, idempotency key on the call
```

**Rule.** Retry only transient failures of idempotent operations, at one layer, with exponential backoff and jitter.

**Proven by:** `RetryBackoffJitterTest.retriesOnlyTransientFailuresAndGivesUpAfterMaxAttempts`, `RetryBackoffJitterTest.exponentialBackoffWithJitterSpreadsRetriesOut`, `ResilientPaymentServiceSpringTest.declineIsNeverRetriedAndMapsToDeclined`

### M3. "Put a `fallbackMethod` on every resilience annotation to be safe."

**Why it fails.** The aspects nest: Retry wraps CircuitBreaker, which wraps TimeLimiter and Bulkhead. A fallback on an **inner** annotation turns the failure into a normal return value, so the outer Retry never sees an error and never retries. The breaker's callers see "success". This module hit it.

```java
@Retry(name = "psp", fallbackMethod = "pending")
@CircuitBreaker(name = "psp", fallbackMethod = "pending")   // Wrong: the inner fallback swallows the failure

@Retry(name = "psp", fallbackMethod = "pending")             // Right: fallback on the OUTERMOST only
@CircuitBreaker(name = "psp")
```

**Rule.** Put one fallback, on the outermost aspect, and know the order: Retry, then CircuitBreaker, then RateLimiter, then TimeLimiter, then Bulkhead.

**Proven by:** `ResilientPaymentServiceSpringTest.transientFailuresAreRetriedTransparently`, `ResilientPaymentServiceSpringTest.failureInjection_pspOutageOpensTheBreakerAndFallbackQueuesPayments`

### M4. "A circuit breaker should count every exception."

**Why it fails.** "Insufficient funds" and "card declined" are **business outcomes**, not dependency failures. Counting them opens the breaker on a healthy PSP during a busy hour of declines, and then *all* customers fail fast.

```yaml
record-exceptions: [PspUnavailableException, TimeoutException]
ignore-exceptions: [PspDeclinedException]       # a decline is not a PSP failure
```

**Rule.** The breaker records infrastructure failures only, and its window has a sensible minimum number of calls.

**Proven by:** `CircuitBreakerBulkheadTimeoutTest.circuitBreakerOpensOnFailureRateFastFailsThenProbesInHalfOpen`

### M5. "A fallback should keep the customer happy: approve and sort it out later."

**Why it fails.** A fallback that **fakes success** moves money without authorisation, or tells a customer "paid" when nothing happened. In payments, an optimistic fallback is a financial loss.

```java
Result pending(..., Exception e) { return approved(); }            // Wrong
Result pending(..., Exception e) { return new Result(id, "PENDING", "queued for retry"); }   // Right: honest
```

**Rule.** Fallbacks are honest: PENDING plus an asynchronous retry with the same idempotency key, cached data marked stale, or a clear failure.

**Proven by:** `ResilientPaymentServiceSpringTest.failureInjection_pspOutageOpensTheBreakerAndFallbackQueuesPayments`, `ResilientPaymentServiceSpringTest.failureInjection_slowPspIsCutOffByTheTimeLimiter`

### M6. "Under overload, queue the requests so none are lost."

**Why it fails.** Queues turn overload into latency. Every queued request now waits past its client's timeout, so the client retries, adding more load. Goodput drops to zero (congestion collapse) while CPU stays at 100%.

```java
new ThreadPoolExecutor(..., new LinkedBlockingQueue<>())          // Wrong: unbounded wait
if (!shedder.tryAcquire(priority)) return 503 + "Retry-After: 1"  // Right: reject early, cheap, honest
```

**Rule.** Bound concurrency, reject early with 503 and `Retry-After`, and shed low-priority traffic (reports) before high-priority traffic (payments).

**Proven by:** `LoadSheddingTest.excessLoadIsRejectedImmediatelyAndLowPriorityGoesFirst`, `LoadSheddingFilterTest.failureInjection_overloadShedsReportsWith503AndRetryAfter`, `CircuitBreakerBulkheadTimeoutTest.bulkheadCapsConcurrencyAndRejectsTheRestImmediately`

### M7. "Wrapping checked exceptions in a filter is harmless."

**Why it fails.** Changing the exception type changes how the container and upstream handlers react. An `IOException` from a client disconnect, re-thrown as `RuntimeException`, becomes a logged 500. This module's load-shedding filter used to wrap `IOException`/`ServletException` that way; it now propagates them unchanged, and a test also checks that permits are released on every path.

**Rule.** Filters propagate exceptions unchanged, and release resources in `finally`.

**Proven by:** `LoadSheddingFilterTest.checkedExceptionsFromTheChainPropagateUnchanged`

---

## Advanced topics made clear

### A1. Circuit breaker states

```
CLOSED ──(failure rate ≥ threshold over the window, ≥ min calls)──▶ OPEN ──(wait)──▶ HALF_OPEN
   ▲                                                                                    │ N probe calls
   └──────────────────── probes succeed ◀────────────────────────────────────────────────┘ probes fail → OPEN
```

While OPEN, calls fail instantly (`CallNotPermittedException`), which protects both you and the dependency. Add a **slow-call** threshold to catch brown-outs that never error.

### A2. Sizing a bulkhead with Little's law

`concurrency = throughput × latency`. 100 req/s × 0.2 s means 20 concurrent calls. Set the bulkhead slightly above that, with `max-wait-duration: 0` so excess work is rejected rather than queued.

**Proven by:** `CircuitBreakerBulkheadTimeoutTest.timeLimiterCutsOffSlowCallsAndCancelsTheFuture`

### A3. Deadline budgets

If your SLO is 1 s and you call A and then B, A's and B's timeouts plus retries must fit *inside* 1 s. Propagate the remaining budget downstream, so dependencies stop working on requests the caller has already given up on.

---

## Takeaway

1. Every call has a timeout.
2. Retry only transient, idempotent failures, once, with jitter.
3. Fallbacks go on the outermost aspect, and must be honest.
4. Breakers count infrastructure failures, not business outcomes.
5. Shed load early, by priority. Never queue unboundedly.
