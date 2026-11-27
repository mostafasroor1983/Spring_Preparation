package com.fintech.internals.p02_proxy;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;

/** Lower @Order value = outermost. Order 0 wraps CountingAspect (order 1). */
@Aspect
@Order(0)
public class TimingAspect {
    @Around("@annotation(com.fintech.internals.p02_proxy.Counted)")
    public Object time(ProceedingJoinPoint pjp) throws Throwable {
        CountingAspect.TRACE.add("timing:before");
        try {
            return pjp.proceed();
        } finally {
            CountingAspect.TRACE.add("timing:after");
        }
    }
}
