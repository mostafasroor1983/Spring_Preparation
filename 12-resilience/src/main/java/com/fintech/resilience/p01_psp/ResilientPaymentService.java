package com.fintech.resilience.p01_psp;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.concurrent.CompletableFuture;

/**
 * Annotation-driven resilience (config in application.yml under resilience4j.*).
 * Aspect order (outermost first): Retry > CircuitBreaker > RateLimiter > TimeLimiter > Bulkhead.
 * So a timeout is seen by the breaker (counts as failure) and then by Retry (may try again).
 *
 * <p>GOTCHA: put {@code fallbackMethod} only on the OUTERMOST annotation. A fallback on an inner aspect converts the
 * failure into a normal return value, so outer aspects (Retry, CircuitBreaker) never observe it.</p>
 *
 * <p>Fallbacks return a {@code PENDING} authorization: the payment is queued for later instead of failing the
 * customer, which is the right trade-off for a PSP outage but NOT for a decline.</p>
 */
@Service
public class ResilientPaymentService {

    public record Result(String paymentId, String status, String detail) {}

    private final PspClient psp;

    public ResilientPaymentService(PspClient psp) {
        this.psp = psp;
    }

    @Retry(name = "psp", fallbackMethod = "pending")
    @CircuitBreaker(name = "psp")   // NO fallback here: an inner fallback swallows the exception and Retry never retries
    public Result authorize(String paymentId, BigDecimal amount) {
        PspClient.Authorization a = psp.authorize(paymentId, amount);
        return new Result(paymentId, a.status(), a.pspRef());
    }

    @TimeLimiter(name = "psp")      // inner: TimeoutException propagates to the breaker and is recorded as a failure
    @CircuitBreaker(name = "psp", fallbackMethod = "pendingAsync")
    public CompletableFuture<Result> authorizeAsync(String paymentId, BigDecimal amount) {
        return CompletableFuture.supplyAsync(() -> {
            PspClient.Authorization a = psp.authorize(paymentId, amount);
            return new Result(paymentId, a.status(), a.pspRef());
        });
    }

    // --- fallbacks: most specific exception type wins ---

    Result pending(String paymentId, BigDecimal amount, PspDeclinedException declined) {
        return new Result(paymentId, "DECLINED", declined.getMessage()); // business outcome, never retried
    }

    Result pending(String paymentId, BigDecimal amount, CallNotPermittedException open) {
        return new Result(paymentId, "PENDING", "circuit open: queued for retry");
    }

    Result pending(String paymentId, BigDecimal amount, Exception e) {
        return new Result(paymentId, "PENDING", "psp unavailable: " + e.getClass().getSimpleName());
    }

    CompletableFuture<Result> pendingAsync(String paymentId, BigDecimal amount, Exception e) {
        return CompletableFuture.completedFuture(new Result(paymentId, "PENDING", e.getClass().getSimpleName()));
    }
}
