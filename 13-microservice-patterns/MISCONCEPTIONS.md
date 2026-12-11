# 13 Microservice Patterns: Misconceptions and Advanced Topics

> Discovery, clients, gateways, BFFs, configuration, migration and contracts: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "Splitting into services makes the system decoupled."

**Why it fails.** Services that share a database, deploy in lockstep, or call each other synchronously in long chains form a **distributed monolith**. You keep all the old coupling and add network failures, partial outages and latency on top.

**Rule.**
- Each service owns its data.
- Propagate state changes as events (module 10), and keep synchronous call chains shallow.
- Protect interfaces with consumer-driven contracts.
- Lockstep deploys are the smell to watch for.

**Proven by:** `LedgerProviderContractTest.ledgerHonoursEveryConsumerContract`, `PaymentsConsumerContractTest.feignClientUnderstandsTheContractedResponses`

### M2. "The service registry always knows which instances are alive."

**Why it fails.** Eureka is **AP**: entries live until heartbeats stop for about 90 s, and *self-preservation* keeps them through mass heartbeat loss. Clients can and will pick a dead instance.

**Rule.** Clients assume the registry may be stale: short connect timeouts, retry on *another* instance for idempotent calls, and circuit breakers. On Kubernetes, prefer Service DNS plus readiness probes.

**Proven by:** `EurekaDiscoveryTest.consumerFindsProviderThroughTheRegistryAndCallsItByName`

### M3. "Feign's defaults are production-ready."

**Why it fails.** The default Feign read timeout is **60 s**, and error responses become a generic `FeignException`. A slow ledger holds payments' threads for a minute, and a 404 is indistinguishable from a 500.

```java
@FeignClient(name = "ledger-service")                                   // Wrong: defaults
// Right: timeouts in config, and an ErrorDecoder that maps 404 → AccountNotFoundException
spring.cloud.openfeign.client.config.ledger-service.read-timeout: 500
```

**Rule.** Configure timeouts per client, decode errors into domain exceptions, and keep money as `BigDecimal` across the wire.

**Proven by:** `FeignBffStranglerTest.failureInjection_slowDownstreamIsCutByFeignReadTimeout`, `FeignBffStranglerTest.feignResolvesLogicalServiceNameAndDecodesBigDecimalMoney`

### M4. "A BFF should wait for every downstream so the screen is complete."

**Why it fails.** Then the slowest *optional* dependency (offers, recommendations) sets the latency of the whole home screen, and its outage takes the screen down.

```java
var accounts = supplyAsync(...); var offers = supplyAsync(...);            // in parallel
offers.completeOnTimeout(List.of(), 300, MILLISECONDS)                     // Right: optional → degrade
      .exceptionally(e -> List.of());
// critical data (accounts) missing → fail the request (404/503), never invent it
```

**Rule.** Fetch in parallel with a timeout per call. Optional data degrades with a flag; critical data fails the request.

**Proven by:** `FeignBffStranglerTest.failureInjection_bffDegradesWhenANonCriticalDownstreamFails`, `FeignBffStranglerTest.bffPropagatesNotFoundForTheCriticalCall`, `FeignBffStranglerTest.bffAggregatesAndShapesForTheMobileScreen`

### M5. "The gateway is a good place for business rules: it sees every request."

**Why it fails.** The gateway then becomes a shared monolith that every team must change and redeploy. It also doesn't own the data the rules need.

**Rule.**
- **The gateway** handles cross-cutting concerns: TLS, authentication, coarse authorisation, rate limits, routing, headers.
- **The owning service** holds the business rules.
- **The BFF** shapes responses for one client.

**Proven by:** `ApiGatewayTest.routesByPathStripsPrefixAndAddsHeaders`

### M6. "A migration is rewrite, then switch."

**Why it fails.** A big-bang switch bets the business on one day, and rollback means another big bang. Legacy formats also leak into the new code (numeric currency codes, minor units, status letters).

```java
// Right: strangler + anti-corruption layer
router.route(customerId)    // config-driven %, sticky per customer, so rollback is a config change
acl.translate(legacyRecord) // ISO 826 → GBP, 12345 minor units → 123.45, 'A' → ACTIVE, corrupt → rejected
```

**Rule.** Migrate one capability at a time behind a facade, translate at the boundary, reconcile, then delete the old path.

**Proven by:** `FeignBffStranglerTest.stranglerRoutesByMigrationPlanStickyPerCustomer`, `AntiCorruptionLayerTest.respectsCurrencyMinorUnits`, `AntiCorruptionLayerTest.rejectsCorruptLegacyDataAtTheBoundary`

### M7. "Config Server values are typed like my YAML."

**Why it fails.** Remote configuration goes through the same YAML-to-string-to-binder pipeline: an unquoted `5000.00` is served as `5000.0`. Secrets in the Git-backed config repo are also plain text, visible to everyone with repo access.

**Rule.** Quote money, keep secrets in a secret manager (Vault, Kubernetes Secrets), and test that remote values override local defaults.

**Proven by:** `ConfigServerTest.clientImportsConfigurationAtStartupOverridingLocalDefaults`, `ConfigServerTest.serverExposesEnvironmentPerApplicationAndProfile`

---

## Advanced topics made clear

### A1. A sidecar moves concerns out of the process

```
app ──localhost──▶ sidecar ──network──▶ upstream
                    • adds correlation id     • timeout → 504
                    • retries idempotent only • dead upstream → 502
```

The benefit is uniform behaviour across languages, owned by the platform team. The cost is an extra hop, resources per pod, and two places where retries could be configured (pick one).

**Proven by:** `SidecarProxyTest.addsCorrelationIdAndSidecarHeaderTransparently`, `SidecarProxyTest.failureInjection_timeoutBecomes504AndDeadUpstreamBecomes502AfterRetries`

### A2. Consumer-driven contracts in three moves

1. Each consumer writes down the exact requests and response fields it depends on (JSON contracts here; Pact or Spring Cloud Contract in industry).
2. The **provider** build replays every contract against the real app, so breaking a consumer fails the provider's CI.
3. The **consumer** build runs against a stub generated from the same contracts, so both sides agree without deploying together.

### A3. Test-harness gotcha: an embedded Eureka server

In tests, the Eureka server, without `eureka.instance.hostname=localhost`, treats the default `localhost:8761` as a replication **peer** and logs connection errors forever. A standalone server must recognise that URL as itself.

---

## Takeaway

1. Own your data, prefer events, and guard interfaces with contracts.
2. Registries can be stale: timeouts, retries elsewhere, breakers.
3. Configure every client's timeouts and decode errors into domain exceptions.
4. A BFF degrades optional data. A gateway holds no business rules.
5. Migrate with a strangler and an ACL. Rollback should be a config change.
