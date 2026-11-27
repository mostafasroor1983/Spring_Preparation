package com.fintech.internals;

import com.fintech.internals.p01_lifecycle.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.BeanCurrentlyInCreationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.*;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Questions 1-10: bean lifecycle, scopes, post-processors, events. Plain AnnotationConfigApplicationContext: no Boot. */
class Q01to10LifecycleTest {

    @BeforeEach
    void reset() {
        LifecycleLog.reset();
    }

    @Configuration
    static class LifecycleConfig {
        @Bean TrackedBean.Dependency dependency() { return new TrackedBean.Dependency(); }
        @Bean(initMethod = "customInit", destroyMethod = "customDestroy") TrackedBean tracked() { return new TrackedBean(); }
        @Bean static RecordingBeanPostProcessor recordingBpp() { return new RecordingBeanPostProcessor(); }
    }

    @Test
    @DisplayName("Q1: In what order do constructor, injection, *Aware, @PostConstruct, afterPropertiesSet, init-method and BeanPostProcessors run?")
    void q1_startupCallbackOrder() {
        try (var ctx = new AnnotationConfigApplicationContext(LifecycleConfig.class)) {
            assertThat(LifecycleLog.EVENTS).containsSubsequence(
                    "constructor", "setterInjection", "BeanNameAware", "BeanFactoryAware", "ApplicationContextAware",
                    "@PostConstruct", "afterPropertiesSet", "initMethod", "BPP.after");
            // Both BPP.before and @PostConstruct (itself a BPP: CommonAnnotationBeanPostProcessor) precede afterPropertiesSet
            assertThat(LifecycleLog.EVENTS.indexOf("BPP.before")).isLessThan(LifecycleLog.EVENTS.indexOf("afterPropertiesSet"));
        }
    }

    @Test
    @DisplayName("Q2: In what order do @PreDestroy, DisposableBean.destroy and destroy-method run on context close?")
    void q2_destructionOrder() {
        var ctx = new AnnotationConfigApplicationContext(LifecycleConfig.class);
        LifecycleLog.reset();
        ctx.close();
        assertThat(LifecycleLog.EVENTS).containsExactly("@PreDestroy", "destroy", "destroyMethod");
    }

    @Configuration
    static class ProxyingBppConfig {
        @Bean Greeter greeter() { return new PlainGreeter(); }
        @Bean static ShoutingBeanPostProcessor shouting() { return new ShoutingBeanPostProcessor(); }
    }

    @Test
    @DisplayName("Q3: How can a BeanPostProcessor replace a bean with a proxy (the mechanism behind @Transactional)?")
    void q3_beanPostProcessorReturnsProxy() {
        try (var ctx = new AnnotationConfigApplicationContext(ProxyingBppConfig.class)) {
            Greeter greeter = ctx.getBean(Greeter.class);
            assertThat(greeter).isNotInstanceOf(PlainGreeter.class);
            assertThat(java.lang.reflect.Proxy.isProxyClass(greeter.getClass())).isTrue();
            assertThat(greeter.greet("ops")).isEqualTo("HELLO OPS!");
        }
    }

    @Configuration
    static class BfppConfig {
        @Bean TrackedBean.Dependency dependency() { return new TrackedBean.Dependency(); }
        @Bean TrackedBean tracked() { return new TrackedBean(); }
        @Bean static BeanFactoryPostProcessor relabel() {
            return (ConfigurableListableBeanFactory bf) -> {
                LifecycleLog.record("BFPP");
                bf.getBeanDefinition("tracked").getPropertyValues().add("label", "set-by-bfpp");
            };
        }
    }

    @Test
    @DisplayName("Q4: What is the difference between BeanFactoryPostProcessor and BeanPostProcessor?")
    void q4_beanFactoryPostProcessorEditsDefinitionsBeforeAnyBeanExists() {
        try (var ctx = new AnnotationConfigApplicationContext(BfppConfig.class)) {
            // BFPP works on metadata (BeanDefinition) before instantiation; BPP works on instances after.
            assertThat(LifecycleLog.EVENTS.indexOf("BFPP")).isLessThan(LifecycleLog.EVENTS.indexOf("constructor"));
            assertThat(ctx.getBean(TrackedBean.class).getLabel()).isEqualTo("set-by-bfpp");
        }
    }

    @Configuration
    static class ScopeConfig {
        @Bean @Scope("prototype") Counter counter() { return new Counter(); }
        @Bean Holder holder(Counter counter, ObjectProvider<Counter> provider) { return new Holder(counter, provider); }
        record Holder(Counter frozen, ObjectProvider<Counter> provider) {}
    }

    @Test
    @DisplayName("Q5: Singleton vs prototype: what does getBean return?")
    void q5_singletonVsPrototype() {
        try (var ctx = new AnnotationConfigApplicationContext(ScopeConfig.class)) {
            assertThat(ctx.getBean(Counter.class).id()).isNotEqualTo(ctx.getBean(Counter.class).id());
            assertThat(ctx.getBean(ScopeConfig.Holder.class)).isSameAs(ctx.getBean(ScopeConfig.Holder.class));
        }
    }

    @Test
    @DisplayName("Q6: Why does a prototype injected into a singleton never change, and how do you fix it?")
    void q6_prototypeInSingletonIsFrozen() {
        try (var ctx = new AnnotationConfigApplicationContext(ScopeConfig.class)) {
            var holder = ctx.getBean(ScopeConfig.Holder.class);
            assertThat(holder.frozen().id()).isEqualTo(holder.frozen().id());                     // injected once
            assertThat(holder.provider().getObject().id()).isNotEqualTo(holder.provider().getObject().id()); // fresh each call
            // Alternatives: @Lookup method injection, or a scoped proxy (@Scope(proxyMode = TARGET_CLASS)).
        }
    }

    @Configuration
    static class ProtoDestroyConfig {
        @Bean @Scope("prototype") TrackedBean proto() { return new TrackedBean(); }
        @Bean TrackedBean.Dependency dependency() { return new TrackedBean.Dependency(); }
    }

    @Test
    @DisplayName("Q7: Does the container call destroy callbacks on prototype beans?")
    void q7_prototypesAreNotDestroyedByContainer() {
        var ctx = new AnnotationConfigApplicationContext(ProtoDestroyConfig.class);
        ctx.getBean("proto");
        LifecycleLog.reset();
        ctx.close();
        assertThat(LifecycleLog.EVENTS).doesNotContain("@PreDestroy", "destroy"); // caller owns prototype lifecycle
    }

    @Configuration
    static class LazyConfig {
        @Bean @Lazy TrackedBean lazy() { return new TrackedBean(); }
        @Bean TrackedBean.Dependency dependency() { return new TrackedBean.Dependency(); }
    }

    @Test
    @DisplayName("Q8: When is a @Lazy singleton instantiated?")
    void q8_lazyBeansAreCreatedOnFirstAccess() {
        try (var ctx = new AnnotationConfigApplicationContext(LazyConfig.class)) {
            assertThat(LifecycleLog.EVENTS).doesNotContain("constructor");
            ctx.getBean("lazy");
            assertThat(LifecycleLog.EVENTS).contains("constructor");
        }
    }

    static class A { A(B b) {} }
    static class B { B(A a) {} }
    static class LazyB { LazyB(@Lazy A2 a) {} }
    static class A2 { A2(LazyB b) {} }

    @Configuration
    static class CircularConfig {
        @Bean A a(B b) { return new A(b); }
        @Bean B b(A a) { return new B(a); }
    }

    @Configuration
    static class LazyCircularConfig {
        @Bean A2 a2(@Lazy LazyB b) { return new A2(b); }
        @Bean LazyB lazyB(A2 a) { return new LazyB(a); }
    }

    @Test
    @DisplayName("Q9: What happens with a constructor-injection cycle, and how does @Lazy break it?")
    void q9_constructorCycleFailsFast() {
        assertThatThrownBy(() -> new AnnotationConfigApplicationContext(CircularConfig.class).close())
                .isInstanceOf(BeanCreationException.class)
                .hasRootCauseInstanceOf(BeanCurrentlyInCreationException.class);
        try (var ctx = new AnnotationConfigApplicationContext(LazyCircularConfig.class)) {
            assertThat(ctx.getBean(A2.class)).isNotNull(); // @Lazy injects a resolving proxy; better fix: redesign
        }
    }

    record PriceChanged(String pair) {}

    @Configuration
    static class EventConfig {
        static final List<String> RECEIVED = new ArrayList<>();
        @Bean Listeners listeners() { return new Listeners(); }
        static class Listeners {
            @EventListener @Order(2) void second(PriceChanged e) { RECEIVED.add("second:" + Thread.currentThread().getName()); }
            @EventListener @Order(1) void first(PriceChanged e) { RECEIVED.add("first:" + Thread.currentThread().getName()); }
        }
    }

    @Test
    @DisplayName("Q10: Are ApplicationEvents synchronous, and how do you order listeners?")
    void q10_eventsAreSynchronousAndOrdered() {
        try (var ctx = new AnnotationConfigApplicationContext(EventConfig.class)) {
            ctx.publishEvent(new PriceChanged("EURUSD")); // the context itself is the ApplicationEventPublisher
            String me = Thread.currentThread().getName();
            assertThat(EventConfig.RECEIVED).containsExactly("first:" + me, "second:" + me);
            // Async delivery: @Async on the listener (with @EnableAsync) or a custom ApplicationEventMulticaster with an executor.
        }
    }
}
