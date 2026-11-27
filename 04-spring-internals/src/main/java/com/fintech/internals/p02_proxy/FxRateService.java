package com.fintech.internals.p02_proxy;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

public class FxRateService {
    /* Private on purpose: a CGLIB proxy is created via Objenesis, so its OWN fields are never initialised.
       Reading proxy.lookups would be null; always go through a method (delegated to the target). */
    private final AtomicInteger lookups = new AtomicInteger();

    @Cacheable("fx")
    public BigDecimal rate(String pair) {
        lookups.incrementAndGet();
        return new BigDecimal("1.0850");
    }

    @CacheEvict(value = "fx", allEntries = true)
    public void refresh() {}

    public int lookups() {
        return lookups.get();
    }

    public void resetLookups() {
        lookups.set(0);
    }
}
