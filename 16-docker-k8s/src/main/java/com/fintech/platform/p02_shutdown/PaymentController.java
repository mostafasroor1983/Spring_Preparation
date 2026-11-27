package com.fintech.platform.p02_shutdown;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
public class PaymentController {

    private final AtomicInteger inFlight = new AtomicInteger();

    /** A request that takes a while: used to prove graceful shutdown lets in-flight work finish. */
    @GetMapping("/api/payments/settle")
    public Map<String, String> settle(@RequestParam(defaultValue = "0") long workMs) throws InterruptedException {
        inFlight.incrementAndGet();
        try {
            Thread.sleep(workMs);
            return Map.of("status", "SETTLED", "host", System.getenv().getOrDefault("HOSTNAME", "local"));
        } finally {
            inFlight.decrementAndGet();
        }
    }

    /** Settlements currently executing: what a drain check (or a gauge) looks at during shutdown. */
    public int inFlight() {
        return inFlight.get();
    }
}
