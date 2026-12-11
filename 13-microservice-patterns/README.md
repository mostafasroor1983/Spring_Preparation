# 13 Microservice patterns

**Package:** `com.fintech.microservices` · **Run:** `mvn -q test -pl 13-microservice-patterns` · Gateway: `mvn test -pl 13-microservice-patterns -Pgateway`

**Run the services from the jar** (one jar, two deployables, PropertiesLauncher): `java -jar target/13-microservice-patterns-1.0.0.jar` starts payments; add `-Dloader.main=com.fintech.microservices.p01_ledger.LedgerServiceApplication` for ledger.

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

Several Spring Boot apps run **in one JVM on random ports**, each scanning only its own package and loading `application.yml` plus its own `<app>.yml` (`spring.config.name=application,<app>`).

| Pattern | Code | Test |
|---|---|---|
| Service discovery (Eureka) | in-process Eureka server (`eurekatest`), provider + consumer as Eureka clients | `EurekaDiscoveryTest` |
| Declarative client (Feign) + client-side LB | `p02_payments/p02_client/LedgerClient`, `LedgerClientConfig` (error decoder), timeouts in `payments.yml` | `FeignBffStranglerTest` |
| API gateway | Spring Cloud Gateway Server MVC, routes from properties (path predicate, StripPrefix, AddRequestHeader) | `ApiGatewayTest` (`@Tag("gateway")`, `-Pgateway`) |
| BFF | `p02_payments/p04_bff/MobileBffController` (parallel fan-out, screen-shaped payload, graceful degradation) | BFF tests incl. failing and slow downstream |
| Config server | in-process Config Server (native backend) + `spring.config.import=configserver:` | `ConfigServerTest` |
| Strangler fig | `p02_payments/p05_strangler/*` (config-driven, sticky percentage rollout, facade) | `stranglerRoutesByMigrationPlanStickyPerCustomer` |
| Sidecar / ambassador | `p03_sidecar/SidecarProxy` (correlation id, timeout, idempotent-only retry, 502/504 mapping) | `SidecarProxyTest` |
| Anti-corruption layer | `p02_payments/p03_acl/*` (legacy codes, minor units, status letters, dates -> domain) | `AntiCorruptionLayerTest` |
| Consumer-driven contracts | JSON contracts in `src/test/resources/contracts/ledger`, verified by provider, stubbed for consumer | `LedgerProviderContractTest`, `PaymentsConsumerContractTest` |

## Gotchas found while writing the tests

- **Quote money in YAML.** `max-amount: 1000.00` is parsed by SnakeYAML as a double and binds to `BigDecimal` as `1000.0`; the config server even serves it as `5000.0`. Write `"1000.00"`.
- **Spring Framework 6.2 + Boot 3.2 BOM:** Eureka server brings FreeMarker 2.3.32; Spring 6.2 needs 2.3.33 (pinned in the parent POM).
- **Eureka client transport:** Spring Cloud Netflix 4.1 only registers its RestTemplate transport when Glassfish `JerseyClient` is absent. The in-process eureka-server brings Jersey 3, so the test clients add `EurekaJersey3ClientConfig` (Jersey 3 transport bean). Real client services do not depend on eureka-server and need nothing.

## Trade-offs

| Decision | Notes |
|---|---|
| Eureka vs Kubernetes DNS/Services | On Kubernetes, Services + DNS (or Spring Cloud Kubernetes) replace Eureka. Eureka is AP: stale registry entries are possible, so clients retry another instance. |
| Client-side vs server-side load balancing | Client-side (Spring Cloud LoadBalancer) avoids a hop and allows smart choices; server-side (K8s Service, Envoy) is language-agnostic. |
| Feign vs `RestClient`/HTTP Interface | Feign: mature, pluggable encoders/decoders. Spring 6 HTTP Interfaces (`@HttpExchange`) are the native successor. Always set timeouts (Feign default read is 60 s). |
| Gateway vs BFF | Gateway: cross-cutting (auth, rate limit, routing, TLS). BFF: per-client aggregation and shaping, owned by the frontend team. Do not put business logic in the gateway. |
| Config server vs K8s ConfigMaps/Vault | Config server adds versioned Git config + refresh; on K8s, ConfigMaps/Secrets + Vault are common. Never store secrets in plain Git config. |
| Strangler vs big-bang rewrite | Strangler keeps the business running and lets you roll back per route; needs a facade and dual-model translation (ACL) for the duration. |
| Sidecar vs library | Sidecar: polyglot, ops-owned, upgrades without redeploying apps; costs a hop and resources per pod. Library (Resilience4j): cheaper, but per-language. |
| Contract tests vs end-to-end tests | Contracts are fast and catch interface drift at build time; E2E catches integration issues but is slow and flaky. Use both, mostly contracts. |

## Interview Q&A

**Q: How does a Feign call find an instance?** `@FeignClient(name="ledger-service")` -> Spring Cloud LoadBalancer -> `DiscoveryClient` (Eureka/K8s/simple) -> instance list -> round-robin -> HTTP via the configured client with timeouts.

**Q: What does a BFF do when one downstream fails?** Distinguish critical (fail the request) from optional data (degrade with a flag), call in parallel with per-call timeouts, and never let the slowest dependency set the screen's latency.

**Q: Why an ACL?** The legacy model (numeric currency codes, minor units, status letters) would otherwise leak into every new service. Translate and validate once at the boundary; delete the ACL when the legacy system is gone.

**Q: How do you migrate from a monolith safely?** Strangler fig: facade first, then move one capability at a time behind a flag, shadow-read/compare, percentage rollout with sticky routing, reconciliation, then decommission.

**Q: What breaks contract tests?** Renaming/removing fields, changing types (number vs string money), changing status codes or content types. Additive changes are safe if consumers are tolerant readers.

**Q: What should never live in a gateway?** Business rules and orchestration. It should stay a thin, scalable edge: authn, coarse authz, rate limiting, routing, request size limits, TLS termination, observability headers.
