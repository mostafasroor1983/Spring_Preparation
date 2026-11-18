package com.fintech.internals.lifecycle;

import org.springframework.beans.factory.config.BeanPostProcessor;

public class RecordingBeanPostProcessor implements BeanPostProcessor {
    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof TrackedBean) LifecycleLog.record("BPP.before");
        return bean;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof TrackedBean) LifecycleLog.record("BPP.after");
        return bean;
    }
}
