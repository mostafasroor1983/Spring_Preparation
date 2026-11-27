package com.fintech.internals.p01_lifecycle;

import org.springframework.beans.factory.config.BeanPostProcessor;

import java.lang.reflect.Proxy;

/** A BeanPostProcessor that REPLACES the bean with a proxy: exactly how @Transactional/@Async/@Cacheable work. */
public class ShoutingBeanPostProcessor implements BeanPostProcessor {
    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof Greeter target) {
            return Proxy.newProxyInstance(Greeter.class.getClassLoader(), new Class<?>[]{Greeter.class},
                    (proxy, method, args) -> {
                        Object result = method.invoke(target, args);
                        return result instanceof String s ? s.toUpperCase() + "!" : result;
                    });
        }
        return bean;
    }
}
