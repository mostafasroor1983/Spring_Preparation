package com.fintech.internals.p02_proxy;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

@Aspect
@Order(1)
public class CountingAspect {
    public static final Map<String, AtomicInteger> CALLS = new ConcurrentHashMap<>();
    public static final List<String> TRACE = new CopyOnWriteArrayList<>();

    @Around("@annotation(com.fintech.internals.p02_proxy.Counted)")
    public Object count(ProceedingJoinPoint pjp) throws Throwable {
        CALLS.computeIfAbsent(pjp.getSignature().getName(), k -> new AtomicInteger()).incrementAndGet();
        TRACE.add("counting:before");
        try {
            return pjp.proceed();
        } finally {
            TRACE.add("counting:after");
        }
    }

    public static int calls(String method) {
        return CALLS.getOrDefault(method, new AtomicInteger()).get();
    }

    public static void reset() {
        CALLS.clear();
        TRACE.clear();
    }
}
