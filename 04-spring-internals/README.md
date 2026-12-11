# 04 Spring internals: 30 Q&A tests

**Package:** `com.fintech.internals` · **Run:** `mvn -q test -pl 04-spring-internals`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

Every test method *is* an interview question (`@DisplayName("Qn: ...")`) and its body is the answer, executed against the real container. Read them in order:

| Test class | Questions | Topics |
|---|---|---|
| `Q01to10LifecycleTest` | 1-10 | Callback order on startup and shutdown, `BeanPostProcessor` returning proxies, `BeanFactoryPostProcessor`, singleton vs prototype, prototype-in-singleton, prototype destruction, `@Lazy`, constructor cycles, synchronous ordered events |
| `Q11to19ProxyTest` | 11-19 | Self-invocation, JDK vs CGLIB, final/private methods, `@Configuration(proxyBeanMethods)`, aspect ordering, `@Async`, `@Cacheable`, unwrapping proxies, method validation |
| `Q20to30TransactionalTest` | 20-30 | Default rollback rules, `rollbackFor`, rollback-only + `UnexpectedRollbackException`, `REQUIRES_NEW`, `NESTED`, self-invocation, `readOnly`/isolation, `MANDATORY`/`NEVER`/`NOT_SUPPORTED`, timeout, `@TransactionalEventListener`, visibility + `TransactionTemplate` |

## The three mental models to memorise

**1. Bean lifecycle**
```
BeanDefinition (metadata)  --BeanFactoryPostProcessor-->  modified definitions
  -> instantiate (constructor) -> populate (field/setter injection)
  -> *Aware callbacks -> BPP.postProcessBeforeInitialization (incl. @PostConstruct)
  -> InitializingBean.afterPropertiesSet -> init-method -> BPP.postProcessAfterInitialization (proxies created here)
  ... in use ...
  -> @PreDestroy -> DisposableBean.destroy -> destroy-method   (singletons only)
```

**2. Proxies**: every `@Transactional`, `@Async`, `@Cacheable`, `@PreAuthorize`, `@Validated`, `@Retryable`, `@CircuitBreaker` is advice applied by a proxy created in `postProcessAfterInitialization`. Consequences: self-invocation is invisible, final/private methods are not advised, `getClass()` lies, injecting the impl class needs CGLIB (Boot default).

**3. Transactions**: `TransactionInterceptor` -> `PlatformTransactionManager` -> `TransactionSynchronizationManager` (thread-bound resources). Propagation decides whether to join, suspend, or create; the first failing join marks the shared transaction rollback-only.

## Trade-offs

| Decision | Notes |
|---|---|
| CGLIB vs JDK proxies | CGLIB lets you inject concrete classes and advise interface-less beans; JDK proxies are lighter and honest about types. Boot picks CGLIB. |
| Declarative vs programmatic transactions | `@Transactional` is readable but hides boundaries and has proxy pitfalls; `TransactionTemplate` is explicit and composes well in loops/batches. |
| `REQUIRES_NEW` for audit logs | Guarantees the audit row survives business rollback, but doubles connection usage; prefer the outbox pattern (module 10) at scale. |
| Checked exceptions and rollback | Spring's default (commit on checked) is historical EJB behaviour; most teams set `rollbackFor = Exception.class` or use unchecked exceptions only. |

## Rapid-fire extras

- `@Transactional` on an interface method works only for JDK proxies; annotate concrete classes/methods.
- `@Transactional` on a `@Test` rolls back after each test (`TestTransaction` to control); it also hides lazy-loading bugs.
- JPA and `NESTED`: `JpaTransactionManager` only supports savepoints with `JpaDialect` cooperation; Hibernate throws `NestedTransactionNotSupportedException` by default.
- `TransactionSynchronizationManager.registerSynchronization` is the low-level API behind `@TransactionalEventListener`.
- Spring 6.1+ `@Transactional` on virtual threads: thread-bound resources still work because `ThreadLocal` works on virtual threads, but pinning on `synchronized` blocks was a problem before JDK 24.
