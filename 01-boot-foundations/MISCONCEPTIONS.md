# 01 Boot Foundations: Misconceptions and Advanced Topics

> The traps behind auto-configuration, configuration binding, profiles and money in YAML: what people assume, why it fails, a minimal fix, and the test in this module that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry follows the same shape: **Myth**, then **why it fails**, a **minimal example** (wrong, then right), the **rule**, and the test that **proves** it.

---

## Misconceptions

### M1. "`@ConditionalOnMissingBean` works the same in my own `@Configuration`."

**Why it fails.** Conditions are evaluated when a configuration class is *parsed*. Boot guarantees that auto-configuration is parsed **after** all user configuration (a deferred import), so "missing" really means missing. Between two user `@Configuration` classes the order is not defined, so the condition may run before the bean it checks for is registered.

```java
// Wrong: user config, order relative to PaymentsConfig is undefined
@Configuration class Defaults {
  @Bean @ConditionalOnMissingBean FraudChecker fallback() { ... }   // sometimes registered as a duplicate
}

// Right: library-style auto-configuration, listed in META-INF/spring/...AutoConfiguration.imports
@AutoConfiguration class FraudCheckAutoConfiguration {
  @Bean @ConditionalOnMissingBean(FraudChecker.class) FraudChecker thresholdFraudChecker(...) { ... }
}
```

**Rule.** Use back-off conditions only in `@AutoConfiguration` classes. In application code, choose explicitly with `@Primary`, a qualifier or a property.

**Proven by:** `FraudCheckAutoConfigurationTest.backsOffWhenUserDefinesTheirOwnBean`, `FraudCheckAutoConfigurationTest.registersDefaultCheckerWhenNothingElseIsDefined`

### M2. "`1000.00` in YAML binds to `BigDecimal` 1000.00."

**Why it fails.** YAML parses an unquoted `1000.00` as a **float** before Spring sees it. The value reaches the binder as the double `1000.0`, so the `BigDecimal` gets scale 1. `compareTo` still says equal, but `equals`, string formatting, JSON output and scale checks do not.

```yaml
fintech.limits.per-transaction: 1000.00     # Wrong: becomes BigDecimal("1000.0")
fintech.limits.per-transaction: "1000.00"   # Right: string, so BigDecimal("1000.00")
```

**Rule.** Quote every money value in YAML. Test with `equals` (which checks scale) at least once, not only `compareTo`.

**Proven by:** `ProdProfileTest.moneyBindsWithTheScaleWrittenInYaml`

### M3. "Invalid configuration shows up when someone uses it."

**Why it fails.** That is exactly the problem: a `null` or negative limit is found at 3 a.m. by the first payment. With validation on the properties record, binding fails and the context never starts. The bad deploy is rejected by the readiness probe, and the old pods keep serving.

```java
// Wrong: no validation, the first transfer finds the null
@ConfigurationProperties("fintech.limits") record Limits(BigDecimal perTransaction) {}

// Right: fail at startup
@Validated @ConfigurationProperties("fintech.limits")
record Limits(@NotNull @Positive BigDecimal perTransaction, @NotNull Currency currency) {}
```

**Rule.** Every `@ConfigurationProperties` that money depends on gets `@Validated` plus constraints.

**Proven by:** `TestProfileAndValidationTest.negativeLimitFailsStartup`, `TestProfileAndValidationTest.missingCurrencyFailsStartup`

### M4. "`BigDecimal.equals` is fine for comparing limits."

**Why it fails.** `equals` compares value **and scale**: `new BigDecimal("100.0").equals(new BigDecimal("100.00"))` is `false`. A limit check written with `equals`, or a `HashSet<BigDecimal>`, behaves differently for the same amount depending on how it was typed.

```java
amount.equals(limit)            // Wrong: 100.0 vs 100.00 -> false
amount.compareTo(limit) > 0     // Right: numeric comparison
```

**Rule.** Compare money with `compareTo`. Normalise the scale (`setScale(2, HALF_EVEN)`) before using amounts as map keys.

**Proven by:** `DevProfileTest.limitServiceUsesBigDecimalComparison`

### M5. "Profiles are the way to switch features on and off."

**Why it fails.** A profile is a coarse switch for a whole environment. Using one per feature multiplies the combinations nobody tests (`prod,feature-x,feature-y`), and you cannot see which features are on without reading every profile file. A property expresses one feature, has a default, and is visible in `/actuator/env`.

```java
@Profile("fraud-enabled") class ...                                              // Wrong
@ConditionalOnProperty(prefix = "fintech.fraud", name = "enabled",
                       havingValue = "true", matchIfMissing = true) class ...   // Right
```

**Rule.** Use profiles for environments (dev, prod) and properties for features.

**Proven by:** `FraudCheckAutoConfigurationTest.disabledByProperty`, `ProdProfileTest.prodLimitsAndRegion`

### M6. "`LocalDateTime.now()` is fine; tests can just run fast."

**Why it fails.** Cut-offs, daily limits, token expiry and interest all depend on time. Code that reads the system clock cannot be tested at 15:59:59 vs 16:00:00, on a weekend, or across a DST change. Tests then either skip those cases or become flaky.

```java
Instant.now()                                       // Wrong: hidden dependency on the machine clock

@Bean @Profile("!test") Clock clock() { return Clock.systemUTC(); }
Instant.now(clock)                                  // Right: tests inject Clock.fixed(...)
```

**Rule.** Inject a `Clock` bean everywhere time matters.

**Proven by:** `DevProfileTest.systemClockPresentOutsideTestProfile`

---

## Advanced topics made clear

### A1. How auto-configuration really runs, in four steps

1. `@SpringBootApplication` imports `AutoConfigurationImportSelector`, a **deferred** import selector. It runs after every user `@Configuration` has been parsed.
2. It reads all `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` files on the classpath.
3. Cheap filters run first, using pre-computed metadata (`@ConditionalOnClass` without loading the class). The survivors are sorted by `@AutoConfiguration(before/after)`.
4. Bean-level conditions such as `@ConditionalOnMissingBean` run last, when all user beans are already registered. That is why back-off is reliable here and nowhere else.

**See it:** run with `--debug` for the CONDITIONS EVALUATION REPORT, or test every combination in milliseconds with `ApplicationContextRunner`, as `FraudCheckAutoConfigurationTest` does.

### A2. Property precedence without memorising the list

Think of it as **closer to the deploy wins**:
- command-line arguments
- beat environment variables
- beat profile-specific files
- beat `application.yml`
- beat code defaults.

Tests sit on top (`@SpringBootTest(properties=...)`, `@DynamicPropertySource`).

Relaxed binding maps `FINTECH_LIMITS_PERTRANSACTION` to `fintech.limits.per-transaction`, so operators override with env vars and never edit the jar.

### A3. Why records for configuration

A record has one canonical constructor, so Boot binds through it (constructor binding). The object is complete, immutable and validated **before** any bean can see it. A setter-based bean can be observed half-bound and changed later by anyone holding a reference.

---

## Takeaway

1. Back-off conditions belong in auto-configuration, which is processed last. Test every combination with `ApplicationContextRunner`.
2. Quote money in YAML, compare with `compareTo`, and validate properties so bad config stops the deploy, not a payment.
3. Use profiles for environments and properties for features.
4. Time is a dependency: inject `Clock`.
