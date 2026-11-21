# 04 Spring Internals: Interview Guide

> The container, bean lifecycle, post-processors, scopes, proxies and AOP, `@Async`, `@Cacheable`, and `@Transactional` propagation, rollback and events. Every concept is backed by a test named after the interview question.
> Code: `com.fintech.internals` · Run: `mvn -q test -pl 04-spring-internals`

---

## 1. The 60-second pitch

Almost every "Spring magic" annotation is a **proxy** created by a `BeanPostProcessor` after a bean is initialised:

- `@Transactional`
- `@Async`
- `@Cacheable`
- `@PreAuthorize`
- `@Validated`
- `@CircuitBreaker`

If you understand three things, you can explain nearly every production surprise ("why didn't my transaction roll back?", "why is my `@Async` method synchronous?"):

1. When proxies are created.
2. What they can intercept.
3. How `@Transactional` shares state through thread-bound resources.

---

## 2. Mental model 1: bean lifecycle

```
Configuration parsing  ->  BeanDefinitions (metadata only)
  └─ BeanDefinitionRegistryPostProcessor / BeanFactoryPostProcessor  (modify definitions; e.g. PropertySourcesPlaceholderConfigurer)
For each singleton (non-lazy) at refresh():
  1. instantiate (constructor, constructor injection)
  2. populate properties (field/setter @Autowired)
  3. Aware callbacks (BeanNameAware, BeanFactoryAware, ApplicationContextAware...)
  4. BPP.postProcessBeforeInitialization   <- @PostConstruct runs here (CommonAnnotationBeanPostProcessor)
  5. InitializingBean.afterPropertiesSet()
  6. custom init-method
  7. BPP.postProcessAfterInitialization    <- AOP proxies are created here (AbstractAutoProxyCreator)
  ... ContextRefreshedEvent, SmartLifecycle.start(), ApplicationReadyEvent ...
Shutdown (singletons only, reverse dependency order):
  @PreDestroy -> DisposableBean.destroy() -> destroy-method
```

**Tests:** `Q01to10LifecycleTest`, with `TrackedBean` writing to `LifecycleLog`, and `RecordingBeanPostProcessor` / `ShoutingBeanPostProcessor`.

| Q | Concept | Key fact |
|---|---|---|
| 1–2 | Startup and shutdown callback order | The exact order above. Destruction runs in reverse. |
| 3 | BPP can return a different object | `ShoutingBeanPostProcessor` wraps `Greeter`, and callers get the wrapper. That is how AOP works. |
| 4 | `BeanFactoryPostProcessor` | Runs before any bean is created and edits definitions. It must be declared `static @Bean`, so it does not force early creation of its configuration class. |
| 5 | Singleton vs prototype | A prototype gives a new instance per lookup. |
| 6 | Prototype inside a singleton | Injected **once**. Use `ObjectProvider<T>`, `@Lookup`, or a scoped proxy for a fresh instance each time. |
| 7 | Prototype destruction | The container never calls `@PreDestroy` on prototypes. You own their cleanup. |
| 8 | `@Lazy` | Creates the bean on first use, or injects a lazy-resolution proxy. |
| 9 | Constructor cycles | `BeanCurrentlyInCreationException`. Boot 2.6+ also forbids field and setter cycles by default. |
| 10 | Events | `ApplicationEventPublisher` events are **synchronous** and ordered with `@Order`, unless the listener is `@Async`. |

---

## 3. Mental model 2: proxies and AOP

```
caller ──> [Proxy: TransactionInterceptor -> CacheInterceptor -> ... ] ──> target.method()
                                                                              │
                                                       this.other() ──────────┘  (plain call, no advice)
```

| Q | Rule | Why |
|---|---|---|
| 11 | **Self-invocation bypasses advice** | `this` is the target, not the proxy. |
| 12 | JDK vs CGLIB | JDK proxies implement interfaces only, so you cannot inject the implementation class. CGLIB subclasses the class. Boot defaults to CGLIB (`spring.aop.proxy-target-class=true`). |
| 13 | `final` / `private` methods are not advised | A subclass cannot override them. On a CGLIB proxy, a `final` method runs on the proxy instance, whose fields are **uninitialised**, which causes NPEs. |
| 14 | `@Configuration` proxying | Full mode: inter-`@Bean` calls return the singleton. With `proxyBeanMethods=false`, they create new instances (`FullConfig` vs `LiteConfig` fixtures). |
| 15 | Aspect ordering | `@Order` on `@Aspect` classes. A lower value means outer. `TimingAspect` wraps `CountingAspect`. |
| 16 | `@Async` | Needs `@EnableAsync`, a proxy, a `void` or `Future` return, and a sized executor. The default `SimpleAsyncTaskExecutor` creates unbounded threads unless Boot's `ThreadPoolTaskExecutor` is configured. |
| 17 | `@Cacheable` / `@CacheEvict` | Key from arguments (SpEL `key`). `unless`/`condition`. Proxy only. Not transactional by default. |
| 18 | Unwrapping | `AopUtils.isAopProxy`, `AopTestUtils.getTargetObject`, `ClassUtils.getUserClass`. `getClass()` returns `Foo$$SpringCGLIB$$0`. |
| 19 | Method validation | `@Validated` on a class plus constraints on parameters causes `ConstraintViolationException` from `MethodValidationInterceptor`. |

**Fixes for self-invocation**, in order of preference:

1. Move the method to another bean (`InnerTxService`).
2. Use `TransactionTemplate` explicitly.
3. Inject `ObjectProvider<Self>` (or `@Lazy` self) and call through it.
4. `AopContext.currentProxy()` with `exposeProxy=true`. This is ugly.

---

## 4. Mental model 3: `@Transactional`

```
TransactionInterceptor
  └─ PlatformTransactionManager (DataSourceTransactionManager / JpaTransactionManager)
       getTransaction(def) -> binds ConnectionHolder to TransactionSynchronizationManager (ThreadLocal)
       JdbcTemplate / EntityManager look up the thread-bound connection
       commit() / rollback(); triggerAfterCommit -> @TransactionalEventListener(AFTER_COMMIT)
```

| Q | Behaviour | Test method |
|---|---|---|
| 20 | Rolls back on `RuntimeException` and `Error`. **Commits on checked exceptions.** This comes from EJB. | `q20_runtimeExceptionRollsBackCheckedDoesNot` |
| 21 | `rollbackFor = Exception.class` changes that | `q21_rollbackFor` |
| 22 | `REQUIRED` inner failure marks the **shared** transaction rollback-only. Catching it in the outer method does not help: the commit throws `UnexpectedRollbackException`. | `q22_requiredJoinsAndMarksRollbackOnly` |
| 23 | `REQUIRES_NEW` suspends the outer transaction and commits independently, using a **second connection** | `q23_requiresNewCommitsIndependently` |
| 24 | `NESTED` uses a JDBC savepoint. The inner rollback leaves the outer intact. Works with `DataSourceTransactionManager`, not by default with JPA. | `q24_nestedUsesSavepoint` |
| 25 | Self-invocation ignores propagation, so the `REQUIRES_NEW` row dies with the outer transaction | `q25_selfInvocationIgnoresPropagation` |
| 26 | `readOnly` and `isolation` are applied to the JDBC connection | `q26_readOnlyAndIsolationAreAppliedToTheConnection` |
| 27 | `MANDATORY` throws if there is no transaction. `NEVER` throws if there is one. `NOT_SUPPORTED` suspends. | `q27_mandatoryNeverNotSupported` |
| 28 | `timeout` is checked when statements execute, not by interrupting the thread | `q28_timeoutIsCheckedWhenStatementsRun` |
| 29 | `@TransactionalEventListener` (`AFTER_COMMIT` by default) fires only if the commit succeeds | `q29_transactionalEventListenerFiresOnlyAfterCommit` |
| 30 | Uncommitted data is invisible to other connections. `TransactionTemplate` gives explicit boundaries. | `q30_visibilityAndTransactionTemplate` |

### Propagation cheat sheet

| Propagation | Existing transaction | No transaction |
|---|---|---|
| `REQUIRED` (default) | join | create |
| `REQUIRES_NEW` | suspend, then create | create |
| `NESTED` | savepoint | create |
| `SUPPORTS` | join | run without one |
| `NOT_SUPPORTED` | suspend, then run without one | run without one |
| `MANDATORY` | join | throw |
| `NEVER` | throw | run without one |

---

## 5. Pitfalls

1. **`@Transactional` on a private method.** Silently ignored.
2. **Catch-and-continue inside a `REQUIRED` chain.** Ends in `UnexpectedRollbackException` at commit (Q22). Module 07 hit this and moved duplicate-key handling **outside** the transactional method.
3. **`REQUIRES_NEW` under load.** Each nesting level holds an extra connection. With pool size N and N concurrent outer transactions, every thread waits for a second connection that never comes, so the pool deadlocks itself. Module 06 `PoolSelfDeadlockTest` reproduces this.
4. **Remote calls inside a transaction.** The lock and connection are held for the duration of an HTTP call. Call the PSP outside the transaction, or use the outbox pattern.
5. **Publishing events from inside a transaction to Kafka directly.** The message is sent even if the transaction rolls back. Use `@TransactionalEventListener` or the outbox.
6. **`@Async` returning a value without `CompletableFuture`.** The caller gets `null`.
7. **Test fixtures scanned by `@SpringBootTest`.** `@Configuration` classes in test packages under the main package get picked up. This repo moved them to `com.fintech.fixtures`.

---

## 6. Interview Q&A

### Fundamentals

**Q1. `BeanFactory` vs `ApplicationContext`?**
`BeanFactory` is the core DI container and lazy. `ApplicationContext` adds eager singleton creation, event publishing, i18n (`MessageSource`), resource loading, environment and profiles, and automatic BPP/BFPP registration. You always use `ApplicationContext`.

**Q2. What scopes exist?**
`singleton` (default, one per container), `prototype`, and the web scopes `request`, `session` and `application`, plus `websocket`. Custom scopes (for example `@RefreshScope`) implement `Scope`.

**Q3. How do you inject a prototype into a singleton and get a fresh one each time?**
Use `ObjectProvider<T>.getObject()`, a `@Lookup` method, or `@Scope(value = "prototype", proxyMode = TARGET_CLASS)`. Plain injection resolves only once (Q6).

**Q4. `@PostConstruct` vs constructor logic?**
In the constructor, field and setter injection have not happened yet, and proxies do not exist. `@PostConstruct` runs after injection, but still before the AOP proxy is created. So `@Transactional` calls on `this` inside `@PostConstruct` are not transactional. Use `ApplicationReadyEvent` or `SmartLifecycle` for start-up work that needs proxies.

**Q5. What is a `BeanPostProcessor`? Give real examples.**
A hook around initialisation of every bean. Examples:
- `AutowiredAnnotationBeanPostProcessor` (injection)
- `CommonAnnotationBeanPostProcessor` (`@PostConstruct`, `@PreDestroy`)
- `AnnotationAwareAspectJAutoProxyCreator` (AOP proxies)
- `ConfigurationPropertiesBindingPostProcessor`
- `AsyncAnnotationBeanPostProcessor`

**Q6. JDK dynamic proxy vs CGLIB?**
A JDK proxy implements the bean's interfaces, so you must inject by interface. CGLIB generates a subclass, so it works without interfaces but cannot advise `final` methods or classes. Boot uses CGLIB by default to avoid "cannot inject `FooImpl`" surprises.

### Intermediate

**Q7. Why does self-invocation skip `@Transactional`?**
The proxy wraps the bean from the outside. A call to `this.method()` happens inside the target object and never passes through the proxy's interceptor chain.

**Q8. Which exceptions roll back a transaction by default?**
Unchecked ones (`RuntimeException`) and `Error`. Checked exceptions commit. Change this with `rollbackFor` or `noRollbackFor`, or adopt a rule of only throwing unchecked domain exceptions.

**Q9. Explain `UnexpectedRollbackException`.**
An inner `REQUIRED` method failed, and the interceptor marked the shared transaction rollback-only. The outer method caught the exception and tried to commit. The manager refuses, rolls back, and throws so the caller cannot believe the commit happened.

**Q10. `REQUIRES_NEW` vs `NESTED`?**
- **`REQUIRES_NEW`** is a fully independent physical transaction on a separate connection. It commits even if the outer one rolls back, and it cannot see the outer transaction's uncommitted rows.
- **`NESTED`** is one physical transaction with a savepoint. An inner rollback goes back to the savepoint, and an outer rollback undoes everything, inner work included.

**Q11. How does `@TransactionalEventListener` work?**
Publishing inside a transaction registers a `TransactionSynchronization`. The listener runs in `afterCommit` (or `BEFORE_COMMIT`, `AFTER_ROLLBACK`, `AFTER_COMPLETION`). If there is no transaction, the event is dropped unless `fallbackExecution = true`. Code in `AFTER_COMMIT` cannot write through the same transaction. Use `REQUIRES_NEW` for that.

**Q12. Why does an `@Async` method run synchronously?**
- It is self-invoked.
- `@EnableAsync` is missing.
- The method is `private` or `final`.
- The bean is not a Spring bean (`new`-ed).

Also check `void` exception handling (`AsyncUncaughtExceptionHandler`) and executor sizing.

### Senior

**Q13. How are AOP proxies chosen and ordered when a bean has `@Transactional`, `@Cacheable` and `@PreAuthorize`?**
One proxy holds a chain of advisors sorted by `Ordered`. Security is typically outermost, so a denied call never opens a transaction. Caching versus transaction order matters too. If the cache is inside the transaction, a cached value may come from data that later rolls back. Set the order with `@EnableTransactionManagement(order=...)` and `@EnableCaching(order=...)`.

**Q14. When would you prefer `TransactionTemplate` over `@Transactional`?**
- Batch loops where each chunk commits separately.
- Code that must not depend on proxies (no self-invocation trap).
- Mixing transactional and non-transactional steps in one method, such as calling the PSP between two short transactions.
- Libraries where the annotation is hidden from reviewers.

**Q15. What happens to `@Transactional` with virtual threads or reactive code?**
- **Virtual threads:** thread-bound resources still work because `ThreadLocal` works on them. Watch for `synchronized` pinning before JDK 24.
- **Reactive (WebFlux):** you need `ReactiveTransactionManager`. Context propagates through Reactor `Context`, not `ThreadLocal`. Blocking JPA inside reactive code breaks both models.

**Q16. Explain the circular dependency resolution with field injection, and why Boot now forbids it.**
Spring exposes an *early reference* through the third-level singleton cache (`singletonFactories`) after instantiation and before population. So A can get a reference to a not-yet-initialised B. If B is later proxied, A may hold the raw object. Boot 2.6 set `allow-circular-references=false` because cycles hide design problems and cause subtle proxy bugs.

### Scenario

**Q17. "We save an audit record and then the business write fails, but the audit row is gone." Fix it.**
The audit write joined the business transaction. Options:
- Audit in `REQUIRES_NEW`, in a separate bean. It survives the rollback, but costs a second connection.
- Write audit `AFTER_ROLLBACK` / `AFTER_COMPLETION` via a transactional event.
- Better for money: write the audit inside the same transaction for successful operations, and log failures separately. A failed operation did not move money.

**Q18. A `@Cacheable` FX-rate lookup is never cached. Why?**
- It is self-invoked.
- The key includes a varying argument, such as a timestamp.
- `@EnableCaching` is missing.
- An `unless` condition is always true.
- The method is `final`.

Verify with `AopUtils.isAopProxy(bean)` and cache metrics.

**Q19. After adding `final` to a service class, injection fails or NPEs appear. Explain.**
CGLIB cannot subclass a `final` class, so proxy creation fails at startup. With `final` *methods*, the proxy exists, but calls run on the proxy instance with null fields (Q13). Do not mark proxied beans or their methods `final`. Kotlin users rely on the `all-open` plugin for this reason.

---

## 7. Hands-on drills

1. In `Q20to30TransactionalTest`, change `InnerTxService` to `NESTED` with `JpaTransactionManager`. What exception do you get?
2. Add a third aspect with `@Order(0)` and assert the call order.
3. Make `AsyncReporter` self-invoke and assert it now runs on the caller's thread.
4. Add `@TransactionalEventListener(phase = AFTER_ROLLBACK)` and test it.
