package com.fintech.resilience;

import com.fintech.resilience.p01_psp.PspDeclinedException;
import com.fintech.resilience.p01_psp.PspUnavailableException;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetryBackoffJitterTest {

    @Test
    void exponentialBackoffWithJitterSpreadsRetriesOut() {
        IntervalFunction f = IntervalFunction.ofExponentialRandomBackoff(Duration.ofMillis(100), 2.0, 0.5); // +-50 %
        List<Long> a = new ArrayList<>(), b = new ArrayList<>();
        for (int attempt = 1; attempt <= 4; attempt++) { a.add(f.apply(attempt)); b.add(f.apply(attempt)); }
        // attempt n is centred on 100 * 2^(n-1): 100, 200, 400, 800 with +-50 % randomisation
        assertThat(a.get(0)).isBetween(50L, 150L);
        assertThat(a.get(3)).isBetween(400L, 1200L);
        assertThat(a).isNotEqualTo(b);                 // jitter: two clients do not retry in lockstep (no thundering herd)
    }

    @Test
    void retriesOnlyTransientFailuresAndGivesUpAfterMaxAttempts() {
        RetryConfig cfg = RetryConfig.custom()
                .maxAttempts(3)
                .intervalFunction(IntervalFunction.ofExponentialBackoff(Duration.ofMillis(5), 2.0))
                .retryExceptions(PspUnavailableException.class)
                .ignoreExceptions(PspDeclinedException.class)
                .failAfterMaxAttempts(true)
                .build();
        Retry retry = Retry.of("psp", cfg);

        AtomicInteger calls = new AtomicInteger();
        Runnable flakyThenOk = Retry.decorateRunnable(retry, () -> { if (calls.incrementAndGet() < 3) throw new PspUnavailableException("503"); });
        flakyThenOk.run();
        assertThat(calls.get()).isEqualTo(3);                                        // 2 retries then success

        calls.set(0);
        Runnable alwaysDown = Retry.decorateRunnable(retry, () -> { calls.incrementAndGet(); throw new PspUnavailableException("503"); });
        assertThatThrownBy(alwaysDown::run).isInstanceOf(PspUnavailableException.class);
        assertThat(calls.get()).isEqualTo(3);                                        // max attempts respected

        calls.set(0);
        Runnable declined = Retry.decorateRunnable(retry, () -> { calls.incrementAndGet(); throw new PspDeclinedException("declined"); });
        assertThatThrownBy(declined::run).isInstanceOf(PspDeclinedException.class);
        assertThat(calls.get()).isEqualTo(1);                                        // never retry a business outcome
        assertThat(retry.getMetrics().getNumberOfFailedCallsWithRetryAttempt()).isEqualTo(1);
    }
}
