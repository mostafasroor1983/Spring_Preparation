# 01 Boot foundations: auto-configuration and profiles

**Package:** `com.fintech.boot` · **Run:** `mvn -q test -pl 01-boot-foundations`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

## What is in here

| Piece | Demonstrates |
|---|---|
| `p03_autoconfig/FraudCheckAutoConfiguration` | A starter-style auto-config registered via `META-INF/spring/...AutoConfiguration.imports`, guarded by `@ConditionalOnProperty` and backing off with `@ConditionalOnMissingBean`. |
| `p01_config/PaymentLimitsProperties` | Record-based `@ConfigurationProperties` with Bean Validation, `BigDecimal` money, fail-fast on bad config. |
| `p01_config/ClockConfig` | `@Profile("!test")` system clock; tests can swap in `Clock.fixed`. |
| `application.yml` | Multi-document YAML with `spring.config.activate.on-profile` for `dev` and `prod`. |
| Tests | `ApplicationContextRunner` for auto-config, `@SpringBootTest` + `@ActiveProfiles` for profiles, bind-validation failure. |

## How Spring Boot auto-configuration actually works

1. `@SpringBootApplication` -> `@EnableAutoConfiguration` -> `AutoConfigurationImportSelector` (a `DeferredImportSelector`, so it runs **after** all user `@Configuration` classes are registered).
2. The selector reads every `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` on the classpath (Boot 2.7+; `spring.factories` before that).
3. Candidates are filtered cheaply first (`@ConditionalOnClass` via ASM metadata, no class loading), then ordered (`@AutoConfigureBefore/After/Order`), then conditions like `@ConditionalOnMissingBean` are evaluated when bean definitions are registered.
4. Because user beans are already registered, `@ConditionalOnMissingBean` sees them and backs off. That is why the same annotation on a user `@Configuration` is unreliable: ordering among user configs is not guaranteed.

Debug with `--debug` (CONDITIONS EVALUATION REPORT) or the `/actuator/conditions` endpoint.

## Profiles

- `spring.profiles.active` is additive; `spring.profiles.default` applies only when nothing is active.
- Profile groups (`spring.profiles.group.prod=prod-db,prod-kafka`) keep deploy manifests short.
- Property precedence (high to low): command line, `SPRING_APPLICATION_JSON`, OS env vars, profile-specific `application-{profile}.yml`, `application.yml`, `@PropertySource`, defaults.
- Never put secrets in YAML. Use env vars / Vault / cloud secret managers; this repo has none.

## Trade-offs

| Choice | Pro | Con |
|---|---|---|
| Records for properties | Immutable, no setters, constructor binding, validation at startup | Needs `@ConfigurationPropertiesScan` or `@EnableConfigurationProperties`; no partial rebinding |
| Auto-config in-house starter | Consistent defaults across 40 services; opt-out by property | Hidden magic for newcomers; conditions must be tested (`ApplicationContextRunner`) |
| `Clock` bean | Deterministic time in tests | One more dependency to wire |

## Interview Q&A

**Q: Difference between `@Component` scanning and auto-configuration?**
Component scanning finds *your* classes under the main package eagerly. Auto-configuration is a deferred import of *library* configuration, conditional on classpath/properties/beans, processed after user config so it can back off.

**Q: Why does `@ConditionalOnMissingBean` misbehave in a regular `@Configuration`?**
Conditions are evaluated when the configuration class is parsed. In user config, parse order is not defined, so the bean you are checking for may not be registered yet. In auto-config the ordering guarantee (after user config) makes it deterministic.

**Q: How do you exclude an auto-configuration?**
`@SpringBootApplication(exclude = ...)`, `spring.autoconfigure.exclude`, or a property-driven `@ConditionalOnProperty` in the library.

**Q: What is the difference between `@Profile` and `@ConditionalOnProperty`?**
`@Profile` is a coarse environment switch (dev/prod); `@ConditionalOnProperty` is a fine-grained feature flag. Prefer properties for features; profiles for environments. Many profiles multiply test matrices.

**Q: How do you make configuration fail fast?**
`@Validated` on the properties class plus `jakarta.validation` constraints. Boot throws `ConfigurationPropertiesBindException` and the app does not start.

**Q: How does Boot decide the `web-application-type`?**
Classpath detection in `WebApplicationType.deduceFromClasspath()`: WebFlux only -> REACTIVE, Servlet present -> SERVLET, else NONE. Override with `spring.main.web-application-type`.

**Q: Why constructor injection?**
Immutability (`final` fields), impossible to construct in an invalid state, trivial to unit test without Spring, circular dependencies are caught at startup instead of being masked.
