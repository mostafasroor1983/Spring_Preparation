package com.fintech.resilience;

import com.fintech.resilience.p01_psp.PspUnavailableException;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CircuitBreakerBulkheadTimeoutTest {

    @Test
    void circuitBreakerOpensOnFailureRateFastFailsThenProbesInHalfOpen() throws Exception {
        CircuitBreaker cb = CircuitBreaker.of("psp", CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(4).minimumNumberOfCalls(4)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMillis(200))
                .permittedNumberOfCallsInHalfOpenState(2)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .recordExceptions(PspUnavailableException.class)
                .build());

        AtomicInteger downstreamCalls = new AtomicInteger();
        Supplier<String> failing = CircuitBreaker.decorateSupplier(cb, () -> { downstreamCalls.incrementAndGet(); throw new PspUnavailableException("503"); });
        Supplier<String> healthy = CircuitBreaker.decorateSupplier(cb, () -> { downstreamCalls.incrementAndGet(); return "ok"; });

        for (int i = 0; i < 4; i++) assertThatThrownBy(failing::get).isInstanceOf(PspUnavailableException.class);
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.OPEN);              // 4/4 failed >= 50 %

        int before = downstreamCalls.get();
        for (int i = 0; i < 10; i++) assertThatThrownBy(healthy::get).isInstanceOf(CallNotPermittedException.class);
        assertThat(downstreamCalls.get()).isEqualTo(before);                         // fast fail: downstream not touched
        assertThat(cb.getMetrics().getNumberOfNotPermittedCalls()).isEqualTo(10);

        Thread.sleep(300);                                                           // waitDurationInOpenState elapsed
        assertThat(healthy.get()).isEqualTo("ok");                                   // probe 1 (HALF_OPEN)
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN);
        assertThat(healthy.get()).isEqualTo("ok");                                   // probe 2 -> enough successes
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void bulkheadCapsConcurrencyAndRejectsTheRestImmediately() throws Exception {
        Bulkhead bulkhead = Bulkhead.of("psp", BulkheadConfig.custom().maxConcurrentCalls(2).maxWaitDuration(Duration.ZERO).build());
        CountDownLatch holding = new CountDownLatch(2), release = new CountDownLatch(1);
        ExecutorService pool = Executors.newCachedThreadPool();
        List<Future<?>> slow = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            slow.add(pool.submit(() -> Bulkhead.decorateRunnable(bulkhead, () -> { holding.countDown(); await(release); }).run()));
        }
        assertThat(holding.await(5, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> Bulkhead.decorateRunnable(bulkhead, () -> {}).run()).isInstanceOf(BulkheadFullException.class);
        assertThat(bulkhead.getMetrics().getAvailableConcurrentCalls()).isZero();
        release.countDown();
        for (Future<?> f : slow) f.get(5, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(bulkhead.getMetrics().getAvailableConcurrentCalls()).isEqualTo(2);
        // A slow PSP can now only occupy 2 threads; the other 198 keep serving balance queries.
    }

    @Test
    void timeLimiterCutsOffSlowCallsAndCancelsTheFuture() {
        TimeLimiter tl = TimeLimiter.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofMillis(200)).cancelRunningFuture(true).build());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<String> slowFuture = pool.submit(() -> { Thread.sleep(5_000); return "late"; });
        long start = System.nanoTime();
        assertThatThrownBy(() -> tl.executeFutureSupplier(() -> slowFuture)).isInstanceOf(TimeoutException.class);
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(1_500);
        assertThat(slowFuture.isCancelled()).isTrue();                              // no zombie work after the deadline
        pool.shutdownNow();
    }

    private static void await(CountDownLatch l) { try { l.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
