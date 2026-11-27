package com.fintech.resilience.p01_psp;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

/** Failure-injection knobs: fail N times, be slow, or decline. */
@Component
public class FakePsp implements PspClient {

    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicInteger failuresRemaining = new AtomicInteger();
    private volatile long latencyMs = 0;
    private volatile boolean decline = false;

    @Override
    public Authorization authorize(String paymentId, BigDecimal amount) {
        calls.incrementAndGet();
        if (latencyMs > 0) sleep(latencyMs);
        if (decline) throw new PspDeclinedException("card declined");
        if (failuresRemaining.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0) throw new PspUnavailableException("503 from PSP");
        return new Authorization("psp-" + paymentId, "AUTHORIZED");
    }

    public void failNext(int n) { failuresRemaining.set(n); }
    public void latency(long ms) { this.latencyMs = ms; }
    public void decline(boolean d) { this.decline = d; }
    public int calls() { return calls.get(); }
    public void reset() { calls.set(0); failuresRemaining.set(0); latencyMs = 0; decline = false; }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
