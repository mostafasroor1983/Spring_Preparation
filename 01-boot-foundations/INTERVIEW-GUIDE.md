# 01 Boot Foundations: Interview Guide

> Auto-configuration, conditions, profiles, externalised configuration, validated `@ConfigurationProperties`, and why constructor injection matters.
> Code: `com.fintech.boot` · Run: `mvn -q test -pl 01-boot-foundations`

---

## 1. The 60-second pitch

Spring Boot is opinionated defaults on top of the Spring Framework. It has three parts:

1. **Starters.** Curated dependency sets.
2. **Auto-configuration.** Conditional `@Configuration` classes that a library ships. They back off when you define your own beans.
3. **Externalised configuration.** Properties from many sources with a defined precedence, bound to typed, validated objects.

In a fintech service, fail-fast configuration matters most. A missing payment limit should stop the app from starting. You should not discover a `null` limit when the first transfer arrives.

---

## 2. Core concepts in depth

### 2.1 What `@SpringBootApplication` really is

```java
@SpringBootConfiguration      // = @Configuration (proxyBeanMethods = true by default)
@EnableAutoConfiguration      // imports AutoConfigurationImportSelector
@ComponentScan                // scans the package of the annotated class and below
```

Scanning starts at the package of the main class. Put the main class in the root package (`com.fintech.boot`). If you put it in a sub-package, beans next to it are silently not found.

### 2.2 The auto-configuration pipeline

| Step | What happens | Why it matters |
|---|---|---|
| 1 | `AutoConfigurationImportSelector` is a `DeferredImportSelector` | It runs **after** all user `@Configuration` classes are parsed. |
| 2 | Reads `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` | Boot 2.7+. `spring.factories` was the old mechanism, and Boot 3 removed it for auto-config. |
| 3 | Exclusions applied (`exclude`, `spring.autoconfigure.exclude`) | Lets you switch off a misbehaving auto-config. |
| 4 | Early filtering with `AutoConfigurationImportFilter` (`OnClassCondition`, `OnBeanCondition`, `OnWebApplicationCondition`) | Uses pre-computed metadata (`spring-autoconfigure-metadata.properties`), so classes are not loaded. Startup is faster. |
| 5 | Sorting with `@AutoConfiguration(before/after)` and `@AutoConfigureOrder` | Example: DataSource config must run before JPA config. |
| 6 | Remaining conditions evaluated as bean definitions are registered | `@ConditionalOnMissingBean` now sees every user bean. |

**In this repo:** `FraudCheckAutoConfiguration` is listed in `src/main/resources/META-INF/spring/...AutoConfiguration.imports`.

```java
@AutoConfiguration
@ConditionalOnProperty(prefix = "fintech.fraud", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(FraudCheckProperties.class)
public class FraudCheckAutoConfiguration {
    @Bean @ConditionalOnMissingBean(FraudChecker.class)
    FraudChecker thresholdFraudChecker(FraudCheckProperties props) { ... }
}
```

- `matchIfMissing = true` means the feature is on by default. Ops can turn it off with one property.
- `@ConditionalOnMissingBean` is the **back-off**. If the application declares its own `FraudChecker`, the default disappears.

### 2.3 The condition family

| Annotation | Matches when | Typical use |
|---|---|---|
| `@ConditionalOnClass` / `OnMissingClass` | A class is or is not on the classpath | Only configure Kafka if `KafkaTemplate` exists |
| `@ConditionalOnBean` / `OnMissingBean` | A bean is or is not already defined | Back-off defaults |
| `@ConditionalOnProperty` | A property has a value | Feature flags |
| `@ConditionalOnWebApplication` | Servlet or reactive context | Web-only filters |
| `@ConditionalOnResource` | A classpath resource exists | Optional config files |
| `@ConditionalOnExpression` | SpEL is true | Last resort, because it is hard to read |
| `@ConditionalOnSingleCandidate` | Exactly one bean of a type exists, or one is `@Primary` | Wire a single `DataSource` |
| `@Profile` | Profile active (it is itself a `@Conditional`) | Environment switches |

Write your own by implementing `Condition` (or `SpringBootCondition` for better report messages) and annotating with `@Conditional(MyCondition.class)`.

### 2.4 Externalised configuration precedence (highest first, simplified)

1. Devtools global settings (dev only)
2. `@TestPropertySource`, `@SpringBootTest(properties=...)`
3. Command-line args `--fintech.region=x`
4. `SPRING_APPLICATION_JSON`
5. Servlet init params, JNDI
6. Java system properties `-D`
7. OS environment variables (`FINTECH_LIMITS_PERTRANSACTION`)
8. `application-{profile}.yml` outside the jar, then inside the jar
9. `application.yml` outside the jar, then inside the jar
10. `@PropertySource` on `@Configuration`
11. `SpringApplication.setDefaultProperties`

**Relaxed binding.** `fintech.limits.per-transaction`, `fintech.limits.perTransaction` and `FINTECH_LIMITS_PERTRANSACTION` all bind to `perTransaction`. Use kebab-case in YAML.

### 2.5 Profiles

- **Multi-document YAML.** Separate documents with `---` and select them with `spring.config.activate.on-profile`. That is what `application.yml` in this module does for `dev` and `prod`.
- **`spring.profiles.default: dev`** applies only when no profile is active. Never default to `prod`.
- **Profile groups.** `spring.profiles.group.prod=prod-db,prod-kafka`.
- **Profile expressions.** `@Profile("!test")` (used by `ClockConfig`), `@Profile("prod & eu")`.
- You cannot activate profiles from a profile-specific document. Boot 2.4+ rejects that.

### 2.6 `@ConfigurationProperties` vs `@Value`

| | `@ConfigurationProperties` | `@Value` |
|---|---|---|
| Binding | Whole tree, relaxed, typed | One key, strict name |
| Validation | `@Validated` + JSR-380 | None |
| Immutability | Records / constructor binding | Field or constructor parameter |
| Metadata / IDE completion | Yes (`spring-boot-configuration-processor`) | No |
| SpEL | No | Yes |

**In this repo**, `PaymentLimitsProperties` is a validated record:

```java
@Validated
@ConfigurationProperties(prefix = "fintech.limits")
public record PaymentLimitsProperties(
        @NotNull @Positive BigDecimal perTransaction,
        @NotNull @Positive BigDecimal dailyPerCustomer,
        @NotNull Currency currency) {}
```

A negative or missing limit throws `ConfigurationPropertiesBindException`, and the context never starts. `TestProfileAndValidationTest.negativeLimitFailsStartup` and `missingCurrencyFailsStartup` prove this.

### 2.7 `Clock` as a bean

`ClockConfig` registers `Clock.systemUTC()` under `@Profile("!test")`. Services take `Clock` in their constructor, so tests can inject `Clock.fixed(...)`. Without it, daily limits, cut-off times, token expiry and interest accrual cannot be tested deterministically.

---

## 3. Code map

| File | Concept | Proven by |
|---|---|---|
| `p03_autoconfig/FraudCheckAutoConfiguration` | Auto-config, property switch, back-off | `FraudCheckAutoConfigurationTest` (4 tests) |
| `p03_autoconfig/FraudCheckProperties` | Properties for the starter | `bindsThresholdFromProperties` |
| `p01_config/PaymentLimitsProperties` | Validated record properties, `BigDecimal` | `TestProfileAndValidationTest` |
| `p01_config/EnvironmentInfo` | Reading the active profile and region | `DevProfileTest`, `ProdProfileTest` |
| `p01_config/ClockConfig` | Profile-guarded `Clock` | `systemClockPresentOutsideTestProfile` |
| `p02_service/LimitCheckService` | `compareTo`, never `equals`, for money | `limitServiceUsesBigDecimalComparison` |

### Why `ApplicationContextRunner` for auto-config tests

```java
new ApplicationContextRunner()
    .withConfiguration(AutoConfigurations.of(FraudCheckAutoConfiguration.class))
    .withUserConfiguration(CustomChecker.class)
    .run(ctx -> assertThat(ctx).hasSingleBean(FraudChecker.class)
                               .getBean(FraudChecker.class).isInstanceOf(Custom.class));
```

It starts a tiny context in milliseconds, with no web server and no scanning. You can test every condition combination. `AutoConfigurations.of` applies the same ordering as real auto-config, while `withUserConfiguration` simulates application beans.

---

## 4. Pitfalls interviewers like

1. **`@ConditionalOnMissingBean` in user config.** Parse order between user configs is undefined, so the check can run before the bean exists. Use it only in auto-config.
2. **`BigDecimal.equals`.** `new BigDecimal("100.0").equals(new BigDecimal("100.00"))` is `false` because the scale differs. Use `compareTo` for money.
3. **Unquoted YAML money.** `1000.00` is parsed by YAML as a float. Binding into `BigDecimal` gives `1000.0`. That is fine numerically, but it surprises anyone who compares strings or scale. Quote the value (`"1000.00"`) to keep the scale.
4. **`@Value` on a static field.** It is silently ignored.
5. **`@Configuration(proxyBeanMethods = false)`.** It is faster, but calling one `@Bean` method from another then creates a *new* instance. Inject the bean as a parameter instead.
6. **Field injection.** It hides dependencies, cannot be `final`, and needs reflection in tests. Also, circular dependencies are now banned by default (`spring.main.allow-circular-references=false` since Boot 2.6).
7. **Secrets in YAML.** Use env vars, Vault, AWS Secrets Manager or Kubernetes Secrets mounted as files (`spring.config.import=configtree:/run/secrets/`).

---

## 5. Interview Q&A

### Fundamentals

**Q1. What problem does Spring Boot solve over plain Spring?**
It removes boilerplate: dependency version alignment (BOM), an embedded server, sensible defaults through auto-configuration, externalised configuration, and production features (Actuator). You still get the whole Spring Framework underneath.

**Q2. What is a starter?**
A dependency-only artifact (for example `spring-boot-starter-web`) that pulls a coherent set of libraries. The behaviour comes from auto-configuration in `spring-boot-autoconfigure` or the library's own `-autoconfigure` module. A custom starter is usually two modules: `x-autoconfigure` (the code) and `x-starter` (the dependencies).

**Q3. Component scanning vs auto-configuration?**
Scanning registers *your* classes under the main package, eagerly and unconditionally. Auto-configuration is a deferred, conditional import of *library* configuration. Because it is processed after your configuration, it can back off.

**Q4. How do you see why an auto-config did or did not apply?**
Run with `--debug` or `debug=true` to get the CONDITIONS EVALUATION REPORT. Or use `/actuator/conditions` at runtime. In tests, `ConditionEvaluationReportLoggingListener` prints it on failure.

**Q5. How do you exclude an auto-configuration?**
`@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)`, the `spring.autoconfigure.exclude` property, or a library-provided `@ConditionalOnProperty` flag such as `fintech.fraud.enabled=false`.

**Q6. `@Profile` vs `@ConditionalOnProperty`?**
`@Profile` is a coarse environment switch. `@ConditionalOnProperty` is a fine-grained feature flag. Prefer properties for features and profiles for environments. Each profile you add multiplies the configurations you must test.

### Intermediate

**Q7. Why must config validation happen at startup?**
A misconfigured limit found at startup is a failed deploy. Kubernetes keeps the old pods and nobody loses money. Found at runtime, it is an incident. With `@Validated` plus constraints, Boot fails with `ConfigurationPropertiesBindException`, and the readiness probe never goes green.

**Q8. How are records bound to `@ConfigurationProperties`?**
Through constructor binding. A record has a single canonical constructor, so Boot binds through it implicitly (since Boot 3.0, no `@ConstructorBinding` is needed when there is one constructor). You still need `@ConfigurationPropertiesScan` or `@EnableConfigurationProperties(X.class)`.

**Q9. How do environment variables map to nested properties?**
Uppercase the name, replace `.` with `_`, and drop dashes. `fintech.limits.per-transaction` becomes `FINTECH_LIMITS_PERTRANSACTION`. List indexes use `_0_`, as in `MY_LIST_0_NAME`.

**Q10. How does Boot decide between Servlet, Reactive and none?**
`WebApplicationType.deduceFromClasspath()`. If only WebFlux is present, it is REACTIVE. If the Servlet API and Spring MVC are present, it is SERVLET (even when WebFlux is also there). Otherwise it is NONE. Override with `spring.main.web-application-type`.

**Q11. Why constructor injection?**
- Fields can be `final`, so the object is immutable.
- The object cannot exist half-wired.
- Dependencies are visible, and too many constructor parameters is a smell.
- Unit tests need no Spring.
- Circular dependencies fail at startup.

Lombok's `@RequiredArgsConstructor` removes the boilerplate.

**Q12. What does `proxyBeanMethods` do?**
With `true` (full mode), the configuration class is CGLIB-subclassed. Calling `a()` inside `b()` returns the singleton from the container. With `false` (lite mode), there is no proxy, startup is faster and GraalVM is friendlier, but inter-bean calls create new objects. Boot's own auto-configs use `false`.

### Senior

**Q13. You are building an internal starter used by 40 services. What do you put in it?**
- `@AutoConfiguration` classes with `@ConditionalOnClass` and `@ConditionalOnMissingBean` so every bean can be overridden.
- Properties with metadata generated by the configuration processor.
- A switch property to disable it.
- `ApplicationContextRunner` tests for each condition combination.
- No component scanning inside the starter.
- Ordering declared with `@AutoConfiguration(after = ...)`.
- Semantic versioning and documented defaults.

**Q14. How would you load configuration from a secrets store without code changes?**
Use `spring.config.import`. Examples: `spring.config.import=optional:configtree:/run/secrets/` for Kubernetes secret files, `vault://`, `aws-secretsmanager:` (Spring Cloud AWS), or `configserver:` (module 13). Imports participate in normal precedence and can be `optional:`.

**Q15. How can you refresh configuration at runtime, and should you?**
Spring Cloud's `@RefreshScope` with `/actuator/refresh` (or Spring Cloud Bus) re-creates the scoped beans. For money limits, prefer an immutable config plus a rolling restart. Runtime refresh makes "what limit was active at 10:03?" hard to answer. If you need dynamic limits, store them in a database table with an audit trail and effective dates.

**Q16. How do you test that the `prod` profile is wired correctly without connecting to prod?**
Use `@SpringBootTest` with `@ActiveProfiles("prod")` and override external endpoints with `@DynamicPropertySource` or Testcontainers. Assert on the bound properties and selected beans, as `ProdProfileTest` does. Add a CI step that starts the jar with `--spring.profiles.active=prod` against a sandbox.

**Q17. Startup is slow (40 s). How do you investigate?**
- `ApplicationStartup` with `BufferingApplicationStartup` and `/actuator/startup` show the slowest bean initialisations.
- Look for eager remote calls in `@PostConstruct`, and Hibernate schema validation on large schemas.
- Large component scans are another cause.
- Fixes: lazy init for non-critical beans (`spring.main.lazy-initialization`), excluding unused auto-configs, Class Data Sharing / AOT, or GraalVM native for CLIs.

### Scenario

**Q18. A teammate's bean is not being picked up. Walk through debugging.**
1. Is it in or below the main class package?
2. Is it annotated, or created with `@Bean`?
3. Is a `@Profile` or condition excluding it? Check the conditions report.
4. Is there another bean of the same type, so the container injected something else?
5. Is the test using a slice (`@WebMvcTest`) that does not load services?

**Q19. Ops changed `FINTECH_LIMITS_PERTRANSACTION` to `-5` by mistake. What happens?**
Validation fails during binding and the new pods crash on start. With a rolling update and a readiness probe, the old ReplicaSet keeps serving, and the deploy is reported as failed. That is exactly the behaviour you want.

**Q20. Two auto-configs both define a `RestClient.Builder`. Which wins?**
Whichever registers first, unless both use `@ConditionalOnMissingBean`. In that case the first registered wins and the second backs off. Control the order with `@AutoConfiguration(before = ...)`. If both register unconditionally, you get `NoUniqueBeanDefinitionException` at injection. Fix it with `@Primary` or a qualifier.

---

## 6. Hands-on drills

1. Add `@ConditionalOnClass(name = "com.example.Missing")` to `FraudCheckAutoConfiguration` and watch `registersDefaultCheckerWhenNothingElseIsDefined` fail. Explain why.
2. Change `per-transaction` to `0` in the `dev` profile and run `DevProfileTest`.
3. Write an `ApplicationContextRunner` test for `fintech.fraud.enabled=false` *and* a user bean. What should the context contain?
4. Move `BootFoundationsApplication` into a sub-package and explain the failure.
