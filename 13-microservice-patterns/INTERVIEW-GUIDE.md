# 13 Microservice Patterns: Interview Guide

> Service discovery (Eureka), declarative HTTP clients (OpenFeign) with client-side load balancing, API gateway (Spring Cloud Gateway MVC), Backend-for-Frontend, Config Server, strangler fig migration, sidecar/ambassador, anti-corruption layer, and consumer-driven contract tests.
> Code: `com.fintech.microservices` · Run: `mvn -q test -pl 13-microservice-patterns` · Gateway: `mvn test -Pgateway -pl 13-microservice-patterns`

---

## 1. The 60-second pitch

Microservices trade in-process calls for network calls in exchange for independent deployability and team autonomy. The patterns in this module handle the consequences:

| Concern | Pattern |
|---|---|
| Finding services | Discovery |
| Calling them safely | Feign with timeouts and error decoding |
| One front door | Gateway |
| Client-shaped APIs | BFF |
| Central configuration | Config Server |
| Escaping a monolith | Strangler fig plus an ACL |
| Cross-cutting network concerns | Sidecar |
| Not breaking each other | Consumer-driven contracts |

Several Spring Boot apps run **in one JVM on random ports**, so every pattern is tested for real.

---

## 2. Core concepts in depth

### 2.1 Service discovery (Eureka): `EurekaDiscoveryTest`

```
ledger-service ──register/heartbeat (30 s)──▶ Eureka server ◀──fetch registry (30 s)── payments-service
payments: @FeignClient("ledger-service") → LoadBalancer → DiscoveryClient.getInstances("ledger-service") → pick → HTTP
```

- **Eureka is AP.** Registry entries can be stale for up to about 90 s, and *self-preservation* mode keeps entries during mass heartbeat loss. Clients must retry on another instance.
- **On Kubernetes,** Service DNS plus kube-proxy, or Spring Cloud Kubernetes `DiscoveryClient`, usually replaces Eureka.
- **Gotcha found while building:** with eureka-server on the same classpath (tests only), Spring Cloud Netflix 4.1 does not register its RestTemplate transport because Jersey is present. The tests add `EurekaJersey3ClientConfig`. Real client services need nothing.

### 2.2 Declarative clients (OpenFeign) and load balancing

```java
@FeignClient(name = "ledger-service", configuration = LedgerClientConfig.class)
interface LedgerClient {
  @GetMapping("/ledger/accounts/{id}") Account account(@PathVariable String id);
}
```

- **`LedgerClientConfig`** has an `ErrorDecoder` that maps 404 to `AccountNotFoundException`, a domain exception, instead of a generic `FeignException`.
- **Timeouts** are set in `payments.yml`. The Feign default read timeout is 60 s, which is far too long. `failureInjection_slowDownstreamIsCutByFeignReadTimeout`.
- **Money decoding:** `feignResolvesLogicalServiceNameAndDecodesBigDecimalMoney`.
- **Spring Cloud LoadBalancer** is round-robin by default. It can also be zone-preference, health-check or weighted.
- **Successor:** Spring 6 HTTP Interfaces (`@HttpExchange` + `RestClient`/`WebClient`) do the same thing natively.

### 2.3 API gateway (Spring Cloud Gateway Server MVC): `ApiGatewayTest` (`-Pgateway`)

```yaml
spring.cloud.gateway.mvc.routes:
  - id: ledger
    uri: lb://ledger-service      # or http://...
    predicates: [Path=/api/ledger/**]
    filters: [StripPrefix=1, AddRequestHeader=X-Gateway, true]
```

- **Belongs in the gateway:** TLS termination, authentication (JWT validation), coarse authorisation, rate limiting, request size limits, routing, CORS, and correlation-id and tracing headers.
- **Does not belong:** business logic, orchestration, or data aggregation (that is the BFF's job).
- **MVC vs WebFlux gateway:** Server MVC (Spring Cloud 2023+) runs on servlets and virtual threads. The original Gateway runs on Netty and is reactive.

### 2.4 Backend-for-Frontend (`MobileBffController`)

```
GET /bff/mobile/home/{customer}
  ├─ accounts  (CRITICAL)  ─┐  parallel CompletableFutures,
  ├─ balances  (CRITICAL)   ├─ per-call timeouts
  └─ offers    (OPTIONAL)  ─┘  → failure/timeout ⇒ offers=[] + "degraded": ["offers"]
```

| Test | Shows |
|---|---|
| `bffAggregatesAndShapesForTheMobileScreen` | A screen-shaped payload, so the app makes one round trip |
| `failureInjection_bffDegradesWhenANonCriticalDownstreamFails` | Graceful degradation |
| `bffPropagatesNotFoundForTheCriticalCall` | Critical failures fail the request |

The BFF is owned by the frontend team, with one per client type (mobile, web, partner).

### 2.5 Config Server (`ConfigServerTest`)

- The server uses the native backend (Git in production) and serves `/{application}/{profile}` (`serverExposesEnvironmentPerApplicationAndProfile`).
- The client uses `spring.config.import=configserver:http://...`. Remote values override local defaults (`clientImportsConfigurationAtStartupOverridingLocalDefaults`).
- **Gotcha:** quote money in YAML. An unquoted `5000.00` was served as `5000.0`.
- **Secrets** come from Vault or Kubernetes Secrets, never plain Git. Config Server can decrypt `{cipher}` values, but a secret manager is better.
- **Refresh:** `@RefreshScope` + `/actuator/refresh` or Spring Cloud Bus. Prefer immutable configuration plus a rolling restart for anything that matters (module 01).

### 2.6 Strangler fig (`p02_payments/p05_strangler/*`)

```
client → AccountQueryFacade → StranglerRouter(customerId)
             migration plan (config): {capability: accounts, percent: 30, allowList: [...]}
             hash(customerId) % 100 < percent  → NEW service   (sticky per customer)
             else                              → LEGACY (via ACL)
```

`stranglerRoutesByMigrationPlanStickyPerCustomer`.

**Migration steps:**
1. Put a facade in front of the monolith.
2. Move one capability.
3. Shadow-read and compare.
4. Roll out by percentage, sticky so one customer always sees one system.
5. Reconcile.
6. Go to 100%.
7. Delete the legacy path.

At every step, rolling back is a config change.

### 2.7 Sidecar / ambassador (`SidecarProxy`)

`SidecarProxyTest`:
- Adds a correlation id and an `X-Sidecar` header transparently.
- Applies a timeout and returns **504**.
- Retries **only idempotent methods**, then returns **502** if the upstream is dead.

In production this is Envoy, Istio or Linkerd: mTLS, retries, circuit breaking, telemetry and traffic shifting, without code changes. The costs are an extra hop, CPU and memory per pod, and operational complexity.

### 2.8 Anti-corruption layer (`p02_payments/p03_acl/*`)

`LegacyCoreBanking` returns a `LegacyAccountRecord`, and `CoreBankingAntiCorruptionLayer` translates it into the domain `Account`:

| Legacy field | Domain value |
|---|---|
| ISO numeric currency (`826`) | `Currency` GBP |
| Minor units (`12345`) | `BigDecimal` 123.45, respecting each currency's minor units (JPY 0, BHD 3): `respectsCurrencyMinorUnits` |
| Status letters (`A`/`F`/`C`) | An enum |
| `yyyyMMdd` strings | `LocalDate` |

Corrupt data is **rejected at the boundary** (`rejectsCorruptLegacyDataAtTheBoundary`), so it never spreads. A fixture detail found while building: ISO numeric 999 is actually valid (XXX), so the "invalid" fixture uses 001.

### 2.9 Consumer-driven contracts

- **Contracts** are JSON files in `src/test/resources/contracts/ledger`, each a request plus the expected response shape.
- **Provider side** (`LedgerProviderContractTest`): the real ledger app is called with each contract's request, and the response must match.
- **Consumer side** (`PaymentsConsumerContractTest`): a stub server built from the same contracts, with the real Feign client calling it.
- Both sides use the **same** files, so drift fails the build of whichever side broke the contract.
- **Industry tools:** Pact (with a broker and `can-i-deploy`) and Spring Cloud Contract.

---

## 3. Code map

| Area | Classes | Tests |
|---|---|---|
| Discovery | `eurekatest/EurekaServerTestApp`, `EurekaJersey3ClientConfig` | `EurekaDiscoveryTest` |
| Feign | `p02_payments/p02_client/LedgerClient`, `LedgerClientConfig`, `AccountNotFoundException` | `FeignBffStranglerTest` |
| Gateway | `gatewaytest/GatewayTestApp` (routes in YAML) | `ApiGatewayTest` |
| BFF | `p02_payments/p04_bff/MobileBffController` | `FeignBffStranglerTest` |
| Config | `configtest/ConfigServerTestApp`, `p02_payments/PaymentLimits` | `ConfigServerTest` |
| Strangler | `p02_payments/p05_strangler/*` | `stranglerRoutes...` |
| Sidecar | `p03_sidecar/SidecarProxy` | `SidecarProxyTest` |
| ACL | `p02_payments/p03_acl/*` | `AntiCorruptionLayerTest` |
| Contracts | `test/.../Contracts`, JSON files | provider + consumer tests |
| Apps | `p01_ledger/LedgerServiceApplication`, `p02_payments/PaymentsApplication`, `test/.../Apps` | all |

---

## 4. Pitfalls

1. **Distributed monolith.** Services that must deploy together, share a DB, or call each other synchronously in long chains.
2. **No timeouts on clients.** The Feign default is 60 s.
3. **Business logic in the gateway.**
4. **One generic BFF for all clients.** That is just another monolith.
5. **Secrets in the Config Server Git repo.**
6. **A big-bang rewrite instead of a strangler.**
7. **Leaking legacy models into new services** without an ACL.
8. **Relying only on E2E tests.** They are slow and flaky, and catch drift late.
9. **Chatty synchronous calls.** Prefer events for state propagation (module 10).

---

## 5. Interview Q&A

### Fundamentals

**Q1. Why microservices, and when not?**
- **Why:** independent deployment and scaling, team autonomy, fault isolation, and technology choice per service.
- **When not:** small teams, an unclear domain, or no automation and observability yet. Start with a modular monolith and extract along bounded contexts when the pain is real.

**Q2. What is service discovery?**
A registry of live service instances. Instances register (or are registered by the platform), and clients look up instances by logical name. With client-side discovery, the client picks an instance (Eureka + LoadBalancer). With server-side discovery, a load balancer picks it (Kubernetes Service, AWS ALB).

**Q3. API gateway vs BFF?**
- **The gateway** is a generic edge for cross-cutting concerns: auth, rate limiting, routing and TLS.
- **A BFF** is a client-specific backend that aggregates and shapes data for one UI, and is owned by that UI team.

They are often layered: gateway, then BFF, then domain services.

**Q4. What is the strangler fig pattern?**
Incrementally replacing a legacy system by routing capability by capability to new services behind a facade, until the old system can be removed. It avoids big-bang rewrites.

**Q5. What is an anti-corruption layer?**
A translation boundary that converts another system's model (legacy codes and formats) into your domain model and validates it. Foreign concepts then never leak into your code.

### Intermediate

**Q6. How does Feign + LoadBalancer pick an instance?**
1. The `@FeignClient(name)` proxy builds the request.
2. `LoadBalancerClient` asks the `DiscoveryClient` (Eureka, Kubernetes, or simple) for instances.
3. A `ReactorServiceInstanceLoadBalancer` (round-robin by default) picks one.
4. The request runs with the configured timeouts.
5. The `ErrorDecoder` maps error responses.

**Q7. What happens when Eureka itself is down?**
Clients keep using their cached registry, so existing instances remain callable, but new instances are not discovered. Run Eureka in a peer-replicated cluster. Self-preservation prevents mass deregistration during network issues.

**Q8. How should a BFF handle a slow optional downstream?**
Call all downstreams in parallel, each with its own timeout. Omit optional data that times out and mark the response as degraded. Fail the request only if critical data is missing. The slowest optional call must never set the screen's latency.

**Q9. Config Server vs Kubernetes ConfigMaps?**
Config Server gives Git-versioned, audited configuration across platforms, with encryption and refresh. ConfigMaps are native, simple and declarative alongside the deploy. On Kubernetes, ConfigMaps plus Secrets plus Vault are usually enough. Config Server shines in mixed environments.

**Q10. What do consumer-driven contract tests verify?**
That the provider satisfies the exact requests and responses each consumer depends on, and that consumers work against a stub of that contract. They catch interface drift at build time, without deploying everything together.

### Senior

**Q11. Plan a monolith-to-microservices migration for a core banking system.**
1. Identify bounded contexts (payments, accounts, ledger, KYC) and pick a low-risk, high-value first slice.
2. Put a facade or gateway in front.
3. Build the new service with its own DB, and keep data in sync through CDC from the monolith.
4. Put an ACL at the boundary.
5. Shadow traffic and compare responses.
6. Roll out by percentage, sticky per customer.
7. Run reconciliation jobs.
8. Flip writes, then remove the monolith code.

Measure everything, and keep rollback as a configuration change. Expect years, not months.

**Q12. How do you avoid a distributed monolith?**
- Align services to bounded contexts, and give each its own data.
- Prefer async events for propagation, and keep synchronous calls shallow.
- Use contracts with backward compatibility, deploy independently, and use consumer-driven contracts.
- Avoid shared libraries containing domain models.
- Watch for lockstep deploys as a smell.

**Q13. Sidecar (service mesh) vs library (Resilience4j)?**
- **A mesh** gives polyglot, uniform mTLS, retries, telemetry and traffic shifting, owned by the platform team, at a per-pod cost plus a learning curve.
- **Libraries** are cheaper and richer in application context, such as fallbacks with business meaning.

Commonly, the mesh handles mTLS and telemetry while libraries handle business-aware resilience. Do not configure retries in both.

**Q14. How do you version and evolve service APIs across many consumers?**
Tolerant readers, additive changes, and consumer-driven contracts in CI with `can-i-deploy` gates. Deprecation headers and usage metrics per field or version. Parallel run of v1 and v2 when a break is unavoidable, with sunset dates.

### Scenario

**Q15. After a deploy, payments can't reach ledger: "No instances available for ledger-service".**
- Check whether ledger is registered (Eureka dashboard or Kubernetes endpoints): readiness failing, wrong `spring.application.name`, wrong zone.
- On the client, check the registry cache and the LoadBalancer configuration, and whether a network policy is blocking traffic.
- Roll back if the registration change came with the deploy.

**Q16. The mobile home screen p99 jumped to 4 s.**
- Check BFF traces for which downstream is slow.
- If it is an optional downstream, tighten its timeout and degrade.
- If it is critical, escalate to the owning team, and add caching if the data allows.
- Make sure calls run in parallel, not sequentially.

**Q17. A provider renamed `amount` to `value`, and production broke.**
- Contract tests were missing or not run in the provider pipeline.
- Short term: roll back, or add `amount` back as an alias.
- Long term: CDCs in CI that block the deploy, an additive-only policy, deprecate first, and remove only when consumer usage reaches zero.

---

## 6. Hands-on drills

1. Add a rate-limiting filter to the gateway route and test 429 behaviour.
2. Add a fourth contract (a 404 for an unknown account) and make both sides pass.
3. Change the strangler to shadow-read: call both systems, return legacy, and log differences.
4. Replace Feign with an `@HttpExchange` interface and keep the tests green.
