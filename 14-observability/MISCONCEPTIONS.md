# 14 Observability: Misconceptions and Advanced Topics

> Metrics, traces, logs, SLOs and alerting: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "More tags on a metric means more insight."

**Why it fails.** Every unique combination of tag values is a separate time series. A `paymentId` or `userId` tag creates millions of series and takes down Prometheus. Raw URLs (`/accounts/123`) do the same.

```java
Observation...lowCardinalityKeyValue("payment.id", id)       // Wrong: becomes a metric tag
Observation...highCardinalityKeyValue("payment.id", id)      // Right: span attribute only
           .lowCardinalityKeyValue("currency", currency)     // a bounded set, safe as a tag
```

**Rule.** Metric tags come from small, bounded sets. Ids belong in traces and logs.

**Proven by:** `MetricsAndSloTest.businessMetricsTimersAndSloSlisAreRecorded`

### M2. "Average latency (or p99 per pod) tells me how users feel."

**Why it fails.**
- **Averages hide the tail.** 99 fast requests and 1 ten-second request average out to "fine".
- **Per-pod percentiles cannot be combined.** The average of 20 pods' p99s is not the fleet's p99.

```yaml
management.metrics.distribution.slo.http.server.requests: 100ms,300ms,1s   # Right: histogram buckets
# fleet-wide: good = sum(rate(..._bucket{le="0.3"})) / sum(rate(..._count))
```

**Rule.** Define latency SLIs as "the fraction of requests under the threshold", computed from histogram buckets that can be aggregated.

**Proven by:** `MetricsAndSloTest.prometheusScrapeExposesSloBucketsAndCommonTags`

### M3. "Alert when the error rate goes above 1%."

**Why it fails.** A static threshold is noisy for blips, and slow to notice a sustained small burn that silently uses up the month's error budget. Pages that don't need action teach people to ignore pages.

**Rule.** Alert on **error-budget burn rate**, using two windows per severity:
- **Page** on a 14.4× burn over 1 h *and* 5 min: that spends 2% of the monthly budget in an hour.
- **Ticket** on slow, sustained burns over days.

The long window gives significance; the short one lets the alert reset quickly after a fix.

**Proven by:** `BurnRateAlerterTest.fastBurnPages`, `BurnRateAlerterTest.shortSpikeAloneDoesNotPage`, `BurnRateAlerterTest.alertResetsQuicklyOnceTheIncidentIsFixedThanksToTheShortWindow`, `BurnRateAlerterTest.slowSustainedBurnOpensATicket`, `BurnRateAlerterTest.errorBudgetArithmetic`

### M4. "Tracing works once I add the OpenTelemetry dependency."

**Why it fails.** Context propagates only through **instrumented** clients. `RestClient.create()` (instead of the auto-configured builder), raw thread pools and `@Async` without context propagation all start new traces. The picture breaks exactly at the hop you need.

```java
RestClient.create(url)                       // Wrong: no observation, so no traceparent header
RestClient.Builder builder (injected)        // Right: the observed builder adds the span and traceparent
builder.baseUrl(url).build();
```

**Rule.** Build clients from the observed builders, and propagate context across threads.

**Proven by:** `TracingAndCorrelationTest.oneTraceSpansServerCustomClientAndDownstreamServerSpans`, `TracingAndCorrelationTest.failureInjection_downstreamErrorMarksSpansAsErrors`

### M5. "Accept the caller's correlation id as-is."

**Why it fails.** It is untrusted input that ends up in your logs. A value containing a newline forges log lines (log injection), and a very long value bloats every log entry.

```java
MDC.put("correlationId", request.getHeader("X-Correlation-Id"));    // Wrong
String id = VALID.matcher(h).matches() ? h : UUID.randomUUID().toString();   // Right: validate or replace
try { MDC.put(KEY, id); chain.doFilter(...); } finally { MDC.remove(KEY); }  // and clean up (pooled threads)
```

**Rule.** Validate inbound ids against a strict pattern, and always clear the MDC in `finally`.

**Proven by:** `TracingAndCorrelationTest.missingOrMaliciousCorrelationIdIsReplaced`

### M6. "Logging everything helps debugging."

**Why it fails.**
- **Cost.** Volume costs money, and the signal drowns.
- **Compliance.** Logging a PAN, CVV or full account number is a PCI DSS and GDPR violation that turns your logs into regulated data.
- **Alert fatigue.** ERROR-level noise from expected events trains people to ignore ERROR. This repo removed 30 such lines in module 07.

**Rule.** Structured logs with trace and correlation ids. Expected outcomes go at INFO or WARN, sensitive fields are masked at the source, and sampling is used for high volume.

**Proven by:** `TracingAndCorrelationTest.missingOrMaliciousCorrelationIdIsReplaced`

---

## Advanced topics made clear

### A1. One Observation, three signals

```java
Observation.createNotStarted("payments.process", registry)
    .lowCardinalityKeyValue("currency", "EUR")      // → timer tag + span attribute
    .highCardinalityKeyValue("payment.id", id)      // → span attribute only
    .observe(() -> process());                      // → timer + span + error status + MDC trace ids
```

Instrument once, and the registered handlers turn it into a metric, a span and log context.

### A2. Error budget arithmetic

- An SLO of 99.9% over 30 days gives a budget of 0.1%, which is **43.2 minutes** of full outage.
- A burn rate of 1 spends that budget in exactly 30 days.
- A burn rate of 14.4 spends 2% of it in 1 hour: 0.02 × 720 h / 1 h = 14.4.

### A3. Correlation id vs trace id

A trace id can be sampled away or restarted at trust boundaries. A correlation id is stable and **customer-quotable**: return it in error responses (module 02) and put it on every log line, so support goes from a ticket to a trace in one search.

---

## Takeaway

1. Tags come from bounded sets; ids go in traces.
2. Measure SLIs from histogram buckets. Never average percentiles.
3. Page on burn rate with two windows, not on raw thresholds.
4. Use observed clients and validated correlation ids, and clear the MDC.
5. Log less, structured, masked, at honest levels.
