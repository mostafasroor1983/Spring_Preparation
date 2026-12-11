# 04 Spring Internals: Misconceptions and Advanced Topics

> The container, proxies and `@Transactional`: the "magic" people assume, why it fails, a minimal fix, and the test (named after the interview question) that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "`@Transactional` (or `@Async`, `@Cacheable`) on a method always applies."

**Why it fails.** These annotations are implemented by a **proxy** wrapped around the bean. Only calls that go *through the proxy* are intercepted. `this.otherMethod()` is a plain Java call inside the target object, so the annotation on `otherMethod` is ignored.

```java
@Service class Payments {
  public void batch(List<P> ps) { ps.forEach(this::payOne); }          // Wrong: self-invocation
  @Transactional(propagation = REQUIRES_NEW) public void payOne(P p) {...}   // no new transaction per payment!
}

// Right: call through another bean (or TransactionTemplate)
@Service class Payments { private final PaymentOne one; public void batch(...) { ps.forEach(one::payOne); } }
```

**Rule.** Put proxied behaviour on a *different* bean, or use `TransactionTemplate` for explicit boundaries.

**Proven by:** `Q11to19ProxyTest.q11_selfInvocationBypassesProxy`, `Q20to30TransactionalTest.q25_selfInvocationIgnoresPropagation`

### M2. "Any exception rolls the transaction back."

**Why it fails.** By default Spring rolls back only on **unchecked** exceptions (`RuntimeException`, `Error`). A checked exception *commits* whatever was written before it, a rule inherited from EJB.

```java
@Transactional
void transfer() throws InsufficientFundsChecked {
  debit(a);                                         // committed!
  throw new InsufficientFundsChecked();             // Wrong: checked, so commit
}

@Transactional(rollbackFor = Exception.class) ...   // Right: or use unchecked domain exceptions
```

**Rule.** Use unchecked domain exceptions, or set `rollbackFor = Exception.class` as a team convention.

**Proven by:** `Q20to30TransactionalTest.q20_runtimeExceptionRollsBackCheckedDoesNot`, `Q20to30TransactionalTest.q21_rollbackFor`

### M3. "If I catch the inner exception, the outer transaction can still commit."

**Why it fails.** With `REQUIRED` (the default), inner and outer share **one** physical transaction. When the exception crosses the inner proxy, Spring marks that shared transaction *rollback-only*. Catching it afterwards changes nothing. At commit Spring rolls back and throws `UnexpectedRollbackException`, so you can't believe it committed.

```java
@Transactional void outer() {
  repo.insert("outer");
  try { inner.failsInRequired(); } catch (IllegalStateException ignored) {}   // Wrong: still doomed
}
// Right: NESTED (savepoint) if partial rollback is intended, or REQUIRES_NEW, or handle the error before the proxy
```

**Rule.** Decide where the error is handled *before* it crosses a transactional proxy. Catch-and-continue needs `NESTED` or `REQUIRES_NEW`.

**Proven by:** `Q20to30TransactionalTest.q22_requiredJoinsAndMarksRollbackOnly`, `Q20to30TransactionalTest.q24_nestedUsesSavepoint`

### M4. "`REQUIRES_NEW` is free: just a separate commit."

**Why it fails.** The outer transaction is **suspended, not released**. It keeps its connection while the inner one borrows a **second** connection. Under load, with pool size N and N threads all in an outer transaction, every thread waits for a connection that never comes: the pool deadlocks itself (module 06 reproduces it). The inner transaction also cannot see the outer one's uncommitted rows.

**Rule.** Pool size must be at least concurrency × nesting depth. Keep `REQUIRES_NEW` off hot paths, or replace "audit even on failure" with the outbox pattern.

**Proven by:** `Q20to30TransactionalTest.q23_requiresNewCommitsIndependently`

### M5. "Making a service method `final` (or the class) is harmless."

**Why it fails.** CGLIB proxies are **subclasses**. A `final` class cannot be subclassed, so startup fails. A `final` method cannot be overridden, so it runs **on the proxy instance**, whose fields were never injected: you get `NullPointerException`s in code that "obviously" has its dependencies.

```java
@Service class Fx { private final RateClient client; ...
  @Cacheable("fx") public final BigDecimal rate(String p) { return client.get(p); }  // Wrong: NPE, client is null on the proxy
  @Cacheable("fx") public BigDecimal rate(String p) { ... }                         // Right
}
```

**Rule.** Never mark proxied beans or their advised methods `final`. Private methods are never advised either.

**Proven by:** `Q11to19ProxyTest.q13_finalAndPrivateMethodsAreNotProxied`

### M6. "`@PostConstruct` is a safe place to call my `@Transactional` methods."

**Why it fails.** `@PostConstruct` runs in `postProcessBeforeInitialization`. AOP proxies are created later, in `postProcessAfterInitialization`. Inside `@PostConstruct` you hold the raw target, so `@Transactional`, `@Async` and `@Cacheable` do nothing.

```java
@PostConstruct void warm() { loadRatesTransactionally(); }               // Wrong: no proxy yet

@EventListener(ApplicationReadyEvent.class) void warm() { self.load(); } // Right: everything is proxied
```

**Rule.** Do start-up work that needs proxies on `ApplicationReadyEvent` (or `SmartLifecycle`), never in `@PostConstruct`.

**Proven by:** `Q01to10LifecycleTest.q1_startupCallbackOrder`, `Q01to10LifecycleTest.q3_beanPostProcessorReturnsProxy`

### M7. "A prototype bean injected into a singleton gives me a fresh object each time."

**Why it fails.** Injection happens **once**, when the singleton is created. The singleton keeps that one prototype instance forever, so the scope is effectively lost.

```java
@Autowired PrototypeThing thing;              // Wrong: frozen
@Autowired ObjectProvider<PrototypeThing> p;  // Right: p.getObject() gives a new instance every call
```

**Rule.** Use `ObjectProvider`, `@Lookup` or a scoped proxy when you need a new instance per use.

**Proven by:** `Q01to10LifecycleTest.q6_prototypeInSingletonIsFrozen`

### M8. "Application events are asynchronous."

**Why it fails.** `publishEvent` calls listeners **synchronously, on the publisher's thread, inside its transaction**. A slow listener slows the request, and a failing listener's exception propagates to the publisher.

**Rule.**
- Use `@Async` listeners for fire-and-forget work.
- Use `@TransactionalEventListener(AFTER_COMMIT)` for "only if the data really committed".
- Use the outbox pattern when the event must reach another system.

**Proven by:** `Q01to10LifecycleTest.q10_eventsAreSynchronousAndOrdered`, `Q20to30TransactionalTest.q29_transactionalEventListenerFiresOnlyAfterCommit`

---

## Advanced topics made clear

### A1. The bean lifecycle as one sentence per step

1. **Definitions** are read, and `BeanFactoryPostProcessor`s may edit them. No beans exist yet.
2. **Instantiate**: the constructor runs and constructor injection happens.
3. **Populate**: field and setter injection.
4. **Aware callbacks**: the bean learns its name, its factory and its context.
5. **`postProcessBeforeInitialization`**: `@PostConstruct` runs here.
6. **Init methods**: `afterPropertiesSet`, then a custom init method.
7. **`postProcessAfterInitialization`**: **proxies are created here**, so callers receive the proxy.
8. **Destroy**: `@PreDestroy`, singletons only, in reverse order. Prototypes are never destroyed by the container.

**Proven by:** `Q01to10LifecycleTest.q2_destructionOrder`, `Q01to10LifecycleTest.q7_prototypesAreNotDestroyedByContainer`

### A2. How `@Transactional` shares one transaction across beans

The `TransactionInterceptor` asks the `PlatformTransactionManager` for a transaction. The manager binds the connection to the **current thread** via `TransactionSynchronizationManager`. `JdbcTemplate` and `EntityManager` look up that thread-bound connection, which is why:
- a call on another thread (`@Async`, `CompletableFuture`) is **not** in the transaction;
- `readOnly` and the isolation level are applied to the actual JDBC connection.

**Proven by:** `Q20to30TransactionalTest.q26_readOnlyAndIsolationAreAppliedToTheConnection`, `Q20to30TransactionalTest.q30_visibilityAndTransactionTemplate`

### A3. Propagation in one table

| Propagation | Existing transaction | None |
|---|---|---|
| REQUIRED | join (a shared fate) | create |
| REQUIRES_NEW | suspend, then create (second connection) | create |
| NESTED | savepoint (partial rollback) | create |
| MANDATORY | join | **throw** |
| NEVER | **throw** | run without |
| NOT_SUPPORTED | suspend, then run without | run without |

**Proven by:** `Q20to30TransactionalTest.q27_mandatoryNeverNotSupported`

---

## Takeaway

1. Annotations are proxies: no self-invocation, no `final`, no private methods, no `@PostConstruct` reliance.
2. Checked exceptions commit by default. Catching inside a `REQUIRED` chain cannot save the transaction.
3. `REQUIRES_NEW` costs a second connection, so size the pool or avoid it.
4. Events are synchronous unless you make them otherwise. "After commit" is a choice you must make explicitly.
