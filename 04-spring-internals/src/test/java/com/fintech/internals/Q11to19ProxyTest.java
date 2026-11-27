package com.fintech.internals;

import com.fintech.internals.p02_proxy.*;
import com.fintech.fixtures.FullConfig;
import com.fintech.fixtures.LiteConfig;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.test.util.AopTestUtils;
import org.springframework.validation.beanvalidation.MethodValidationPostProcessor;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Questions 11-19: how Spring AOP proxies work and where they do not. */
class Q11to19ProxyTest {

    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)   // Boot's default (spring.aop.proxy-target-class=true)
    @EnableAsync
    @EnableCaching
    static class CglibConfig {
        @Bean CountingAspect countingAspect() { return new CountingAspect(); }
        @Bean TimingAspect timingAspect() { return new TimingAspect(); }
        @Bean PaymentOpsImpl paymentOps() { return new PaymentOpsImpl(); }
        @Bean AsyncReporter asyncReporter() { return new AsyncReporter(); }
        @Bean FxRateService fxRateService() { return new FxRateService(); }
        @Bean CacheManager cacheManager() { return new ConcurrentMapCacheManager("fx"); }
        @Bean ValidatedService validatedService() { return new ValidatedService(); }
        @Bean static MethodValidationPostProcessor methodValidationPostProcessor() { return new MethodValidationPostProcessor(); }
    }

    @Configuration
    @EnableAspectJAutoProxy   // plain Spring default: JDK dynamic proxies when the bean implements an interface
    static class JdkConfig {
        @Bean CountingAspect countingAspect() { return new CountingAspect(); }
        @Bean PaymentOps paymentOps() { return new PaymentOpsImpl(); }
    }

    static AnnotationConfigApplicationContext cglib;

    @BeforeAll static void start() { cglib = new AnnotationConfigApplicationContext(CglibConfig.class); }
    @AfterAll static void stop() { cglib.close(); }
    @BeforeEach void reset() { CountingAspect.reset(); }

    @Test
    @DisplayName("Q11: Why does calling an annotated method from another method of the same bean skip @Transactional/@Cacheable/@Async?")
    void q11_selfInvocationBypassesProxy() {
        PaymentOps ops = cglib.getBean(PaymentOps.class);
        ops.outer();
        assertThat(CountingAspect.calls("outer")).isEqualTo(1);
        assertThat(CountingAspect.calls("inner")).isZero();   // this.inner() never touched the proxy
        ops.inner();
        assertThat(CountingAspect.calls("inner")).isEqualTo(1);
        // Fixes: move inner() to another bean, inject self via ObjectProvider/@Lazy, or use AopContext.currentProxy() with exposeProxy=true.
    }

    @Test
    @DisplayName("Q12: JDK dynamic proxy or CGLIB: which one do I get, and why can't I inject the implementation class?")
    void q12_jdkVersusCglibProxies() {
        try (var jdk = new AnnotationConfigApplicationContext(JdkConfig.class)) {
            PaymentOps ops = jdk.getBean(PaymentOps.class);
            assertThat(AopUtils.isJdkDynamicProxy(ops)).isTrue();
            assertThatThrownBy(() -> jdk.getBean(PaymentOpsImpl.class)).isInstanceOf(NoSuchBeanDefinitionException.class);
        }
        PaymentOps cglibOps = cglib.getBean(PaymentOps.class);
        assertThat(AopUtils.isCglibProxy(cglibOps)).isTrue();
        assertThat(cglib.getBean(PaymentOpsImpl.class)).isSameAs(cglibOps); // subclass proxy, so the impl type works
    }

    @Test
    @DisplayName("Q13: Why are final and private methods not intercepted?")
    void q13_finalAndPrivateMethodsAreNotProxied() {
        PaymentOpsImpl ops = cglib.getBean(PaymentOpsImpl.class);
        ops.finalMethod();           // CGLIB cannot override final methods
        ops.callsPrivate();          // private methods are invisible to the subclass and reached via this.*
        assertThat(CountingAspect.calls("finalMethod")).isZero();
        assertThat(CountingAspect.calls("privateCounted")).isZero();
    }

    @Test
    @DisplayName("Q14: What does @Configuration(proxyBeanMethods) change about calling one @Bean method from another?")
    void q14_configurationClassProxying() {
        try (var full = new AnnotationConfigApplicationContext(FullConfig.class);
             var lite = new AnnotationConfigApplicationContext(LiteConfig.class)) {
            assertThat(full.getBean(FullConfig.B.class).a()).isSameAs(full.getBean(FullConfig.A.class));
            assertThat(lite.getBean(FullConfig.B.class).a()).isNotSameAs(lite.getBean(FullConfig.A.class));
            assertThat(isCglibEnhanced(full.getBean(FullConfig.class))).isTrue();  // enhanced, but not a SpringProxy
            assertThat(isCglibEnhanced(lite.getBean(LiteConfig.class))).isFalse();
        }
    }

    @Test
    @DisplayName("Q15: How are multiple aspects on the same join point ordered?")
    void q15_aspectOrdering() {
        cglib.getBean(PaymentOps.class).inner();
        assertThat(CountingAspect.TRACE).containsExactly("timing:before", "counting:before", "counting:after", "timing:after");
        // Lowest @Order is outermost. Built-ins: @Transactional advisor order is Ordered.LOWEST_PRECEDENCE unless set in @EnableTransactionManagement(order=...).
    }

    @Test
    @DisplayName("Q16: What does @Async need to work, and why does self-invocation run synchronously?")
    void q16_asyncNeedsProxyAndExecutor() throws Exception {
        AsyncReporter reporter = cglib.getBean(AsyncReporter.class);
        String me = Thread.currentThread().getName();
        assertThat(reporter.threadName().get()).isNotEqualTo(me);          // through proxy: executor thread
        assertThat(reporter.selfInvokedThreadName()).isEqualTo(me);        // self-invocation: caller thread
        // Also: void @Async methods swallow exceptions into AsyncUncaughtExceptionHandler; return CompletableFuture to propagate them.
    }

    @Test
    @DisplayName("Q17: How does @Cacheable decide to skip the method body, and how do you invalidate?")
    void q17_cacheableAndEvict() {
        FxRateService fx = cglib.getBean(FxRateService.class);
        fx.resetLookups();
        fx.refresh();
        assertThat(fx.rate("EURUSD")).isEqualByComparingTo("1.0850");
        fx.rate("EURUSD");
        fx.rate("GBPUSD");
        assertThat(fx.lookups()).isEqualTo(2);     // one miss per distinct key (SimpleKeyGenerator on args)
        fx.refresh();
        fx.rate("EURUSD");
        assertThat(fx.lookups()).isEqualTo(3);
    }

    @Test
    @DisplayName("Q18: How do I get at the real object behind a proxy (tests, equals/hashCode, getClass surprises)?")
    void q18_unwrappingProxies() {
        PaymentOps ops = cglib.getBean(PaymentOps.class);
        assertThat(ops.getClass()).isNotEqualTo(PaymentOpsImpl.class);                   // CGLIB subclass
        assertThat(AopProxyUtils.ultimateTargetClass(ops)).isEqualTo(PaymentOpsImpl.class);
        PaymentOpsImpl target = AopTestUtils.getUltimateTargetObject(ops);
        target.inner();
        assertThat(CountingAspect.calls("inner")).isZero();                               // target call: no advice
    }

    @Test
    @DisplayName("Q19: Is method-level Bean Validation (@Validated) also proxy based?")
    void q19_methodValidationIsAProxy() {
        ValidatedService svc = cglib.getBean(ValidatedService.class);
        assertThat(AopUtils.isAopProxy(svc)).isTrue();
        assertThat(svc.fee(new BigDecimal("100"))).isEqualByComparingTo("1.00");
        assertThatThrownBy(() -> svc.fee(new BigDecimal("-1"))).isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> svc.fee(null)).isInstanceOf(ConstraintViolationException.class);
    }

    /** CGLIB-generated classes carry "$$" in their name (Foo$$SpringCGLIB$$0); replaces deprecated ClassUtils.isCglibProxyClass. */
    private static boolean isCglibEnhanced(Object bean) {
        return bean.getClass().getName().contains(org.springframework.util.ClassUtils.CGLIB_CLASS_SEPARATOR);
    }
}
