package com.fintech.concurrency.p03_async;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Asks several liquidity providers for an FX quote in parallel and picks the best one.
 * <ul>
 *   <li>Dedicated executor: never block the common ForkJoinPool with I/O (it is shared JVM-wide and sized to CPUs).</li>
 *   <li>Per-provider deadline with {@code completeOnTimeout}: a slow provider is dropped, not waited for.</li>
 *   <li>Per-provider {@code exceptionally}: one failing provider cannot fail the whole quote.</li>
 *   <li>{@code allOf} + join only after every future is guaranteed to complete.</li>
 * </ul>
 */
public class FxQuoteService {

    public interface Provider {
        String name();
        BigDecimal quote(String pair) throws Exception;   // blocking call (HTTP/FIX) in real life
    }

    public record Quote(String provider, BigDecimal rate) {}

    private final List<Provider> providers;
    private final Executor executor;
    private final Duration timeout;

    public FxQuoteService(List<Provider> providers, Executor executor, Duration timeout) {
        this.providers = providers;
        this.executor = executor;
        this.timeout = timeout;
    }

    /** Best (lowest) ask among providers that answered in time; empty if none did. */
    public CompletableFuture<java.util.Optional<Quote>> bestQuote(String pair) {
        List<CompletableFuture<Quote>> calls = providers.stream()
                .map(p -> CompletableFuture.supplyAsync(() -> {
                            try {
                                return new Quote(p.name(), p.quote(pair));
                            } catch (Exception e) {
                                throw new java.util.concurrent.CompletionException(e);
                            }
                        }, executor)
                        .completeOnTimeout(null, timeout.toMillis(), TimeUnit.MILLISECONDS) // slow -> null
                        .exceptionally(ex -> null))                                          // failed -> null
                .toList();
        return CompletableFuture.allOf(calls.toArray(CompletableFuture[]::new))
                .thenApply(v -> calls.stream().map(CompletableFuture::join).filter(Objects::nonNull)
                        .min(Comparator.comparing(Quote::rate)));
    }

    /** Combine two independent async results: convert an amount with the best rate and a fee schedule. */
    public CompletableFuture<BigDecimal> convert(BigDecimal amount, String pair, CompletableFuture<BigDecimal> feeRate) {
        return bestQuote(pair)
                .thenApply(q -> q.orElseThrow(() -> new IllegalStateException("no quote for " + pair)).rate())
                .thenCombine(feeRate, (rate, fee) -> amount.multiply(rate).multiply(BigDecimal.ONE.subtract(fee)).setScale(2, RoundingMode.HALF_EVEN));
    }

    /** Hedged request: first provider to answer wins (reduces tail latency at the cost of extra load). */
    public CompletableFuture<Quote> firstQuote(String pair) {
        CompletableFuture<Quote> winner = new CompletableFuture<>();
        for (Provider p : providers) {
            CompletableFuture.runAsync(() -> {
                try {
                    winner.complete(new Quote(p.name(), p.quote(pair)));   // only the first complete() wins
                } catch (Exception ignored) {
                    // others may still succeed
                }
            }, executor);
        }
        return winner.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }
}
