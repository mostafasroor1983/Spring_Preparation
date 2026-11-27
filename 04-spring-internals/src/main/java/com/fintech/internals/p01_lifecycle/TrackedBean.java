package com.fintech.internals.p01_lifecycle;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.*;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;

/** Implements every classic callback so the exact order can be asserted. */
public class TrackedBean implements BeanNameAware, BeanFactoryAware, ApplicationContextAware, InitializingBean, DisposableBean {

    private Dependency dependency;
    private String label = "default";

    public TrackedBean() {
        LifecycleLog.record("constructor");
    }

    @org.springframework.beans.factory.annotation.Autowired
    public void setDependency(Dependency dependency) {
        this.dependency = dependency;
        LifecycleLog.record("setterInjection");
    }

    public void setLabel(String label) { this.label = label; }
    public String getLabel() { return label; }
    public Dependency getDependency() { return dependency; }

    @Override public void setBeanName(String name) { LifecycleLog.record("BeanNameAware"); }
    @Override public void setBeanFactory(BeanFactory beanFactory) throws BeansException { LifecycleLog.record("BeanFactoryAware"); }
    @Override public void setApplicationContext(ApplicationContext ctx) throws BeansException { LifecycleLog.record("ApplicationContextAware"); }

    @PostConstruct public void postConstruct() { LifecycleLog.record("@PostConstruct"); }
    @Override public void afterPropertiesSet() { LifecycleLog.record("afterPropertiesSet"); }
    public void customInit() { LifecycleLog.record("initMethod"); }

    @PreDestroy public void preDestroy() { LifecycleLog.record("@PreDestroy"); }
    @Override public void destroy() { LifecycleLog.record("destroy"); }
    public void customDestroy() { LifecycleLog.record("destroyMethod"); }

    public static class Dependency {
        public Dependency() { LifecycleLog.record("dependencyConstructor"); }
    }
}
