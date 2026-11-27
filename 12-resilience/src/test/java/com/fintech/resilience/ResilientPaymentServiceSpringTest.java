package com.fintech.resilience;

import com.fintech.resilience.p01_psp.FakePsp;
import com.fintech.resilience.p01_psp.ResilientPaymentService;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ResilientPaymentServiceSpringTest {

    @Autowired ResilientPaymentService payments;
    @Autowired FakePsp psp;
    @Autowired CircuitBreakerRegistry registry;

    @BeforeEach
    void reset() {
        psp.reset();
        registry.circuitBreaker("psp").reset();
    }

    @Test
    void transientFailuresAreRetriedTransparently() {
        psp.failNext(2);
        var r = payments.authorize("p-" + UUID.randomUUID(), new BigDecimal("10"));
        assertThat(r.status()).isEqualTo("AUTHORIZED");
        assertThat(psp.calls()).isEqualTo(3);                                   // 1 + 2 retries (max-attempts: 3)
    }

    @Test
    void declineIsNeverRetriedAndMapsToDeclined() {
        psp.decline(true);
        var r = payments.authorize("p-" + UUID.randomUUID(), new BigDecimal("10"));
        assertThat(r.status()).isEqualTo("DECLINED");
        assertThat(psp.calls()).isEqualTo(1);
        assertThat(registry.circuitBreaker("psp").getMetrics().getNumberOfFailedCalls()).isZero(); // ignored by the breaker
    }

    @Test
    void failureInjection_pspOutageOpensTheBreakerAndFallbackQueuesPayments() {
        psp.failNext(1_000);
        for (int i = 0; i < 2; i++) {
            var r = payments.authorize("p-" + i, BigDecimal.ONE);                 // 3 attempts each -> 6 failures recorded
            assertThat(r.status()).isEqualTo("PENDING");
        }
        CircuitBreaker cb = registry.circuitBreaker("psp");
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        int callsBefore = psp.calls();
        var r = payments.authorize("p-x", BigDecimal.ONE);
        assertThat(r.status()).isEqualTo("PENDING");
        assertThat(r.detail()).contains("circuit open");                          // CallNotPermittedException fallback
        assertThat(psp.calls()).isEqualTo(callsBefore);                            // downstream protected from the retry storm
    }

    @Test
    void failureInjection_slowPspIsCutOffByTheTimeLimiter() throws Exception {
        psp.latency(2_000);
        long start = System.nanoTime();
        var r = payments.authorizeAsync("p-slow", BigDecimal.ONE).get(5, TimeUnit.SECONDS);
        assertThat(r.status()).isEqualTo("PENDING");
        assertThat(r.detail()).isEqualTo("TimeoutException");
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(1_500);    // 300ms budget, not 2s
    }
}
