package com.fintech.concurrency;

import com.fintech.concurrency.p03_async.FxQuoteService;
import com.fintech.concurrency.p03_async.FxQuoteService.Provider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompletableFutureTest {

    final ExecutorService io = Executors.newFixedThreadPool(8);

    @AfterEach
    void stop() { io.shutdownNow(); }

    static Provider provider(String name, String rate, long latencyMs, boolean fail) {
        return new Provider() {
            public String name() { return name; }
            public BigDecimal quote(String pair) throws Exception {
                Thread.sleep(latencyMs);
                if (fail) throw new java.io.IOException(name + " down");
                return new BigDecimal(rate);
            }
        };
    }

    @Test
    void parallelFanOutPicksBestAndRunsConcurrently() {
        var svc = new FxQuoteService(List.of(provider("A", "1.0852", 300, false), provider("B", "1.0849", 360, false), provider("C", "1.0860", 270, false)),
                io, Duration.ofMillis(1_500));
        long start = System.nanoTime();
        var best = svc.bestQuote("EURUSD").join().orElseThrow();
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertThat(best.provider()).isEqualTo("B");
        assertThat(ms).isLessThan(700);   // ~max(latencies) = 360 ms, not their sum (930 ms): wide margin for slow CI
    }

    @Test
    void failureInjection_slowAndFailingProvidersAreDroppedNotFatal() {
        var svc = new FxQuoteService(List.of(provider("slow", "1.0000", 2_000, false), provider("broken", "1.0001", 10, true), provider("ok", "1.0850", 20, false)),
                io, Duration.ofMillis(200));
        long start = System.nanoTime();
        var best = svc.bestQuote("EURUSD").join();
        assertThat(best).map(FxQuoteService.Quote::provider).contains("ok");   // slow had the best price but missed the deadline
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(800);
    }

    @Test
    void thenCombineJoinsIndependentResultsAndErrorsPropagate() {
        var svc = new FxQuoteService(List.of(provider("A", "1.10", 10, false)), io, Duration.ofMillis(300));
        CompletableFuture<BigDecimal> fee = CompletableFuture.supplyAsync(() -> new BigDecimal("0.01"), io);
        assertThat(svc.convert(new BigDecimal("100.00"), "EURUSD", fee).join()).isEqualByComparingTo("108.90");

        var none = new FxQuoteService(List.of(provider("down", "1", 10, true)), io, Duration.ofMillis(300));
        assertThatThrownBy(() -> none.convert(BigDecimal.TEN, "EURUSD", fee).join())
                .isInstanceOf(CompletionException.class).hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void hedgedRequestReturnsTheFastestAnswer() {
        var svc = new FxQuoteService(List.of(provider("slow", "1.1", 500, false), provider("fast", "1.2", 20, false)), io, Duration.ofMillis(1000));
        assertThat(svc.firstQuote("EURUSD").join().provider()).isEqualTo("fast");
        var allDown = new FxQuoteService(List.of(provider("x", "1", 10, true)), io, Duration.ofMillis(100));
        assertThatThrownBy(() -> allDown.firstQuote("EURUSD").join()).hasCauseInstanceOf(TimeoutException.class);
    }

    @Test
    void boundedQueueWithCallerRunsAppliesBackpressure() throws Exception {
        // Unbounded queues hide overload until OOM. Bounded queue + CallerRunsPolicy slows the producer instead.
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.CallerRunsPolicy());
        String caller = Thread.currentThread().getName();
        ConcurrentLinkedQueue<String> ranOn = new ConcurrentLinkedQueue<>();
        for (int i = 0; i < 4; i++) pool.execute(() -> { ranOn.add(Thread.currentThread().getName()); sleep(100); });
        pool.shutdown();
        assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        assertThat(ranOn).contains(caller);   // overflow ran on the submitting thread

        ThreadPoolExecutor abort = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1));
        abort.execute(() -> sleep(200));
        abort.execute(() -> sleep(200));
        assertThatThrownBy(() -> abort.execute(() -> { })).isInstanceOf(RejectedExecutionException.class);
        abort.shutdownNow();
    }

    static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
