package com.fintech.problems.p14_retry_scheduler;

import com.fintech.problems.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static com.fintech.problems.p14_retry_scheduler.PaymentRetryScheduler.Outcome.*;
import static org.assertj.core.api.Assertions.assertThat;

class PaymentRetrySchedulerTest {

    final Instant t0 = Instant.parse("2025-01-01T00:00:00Z");
    final MutableClock clock = new MutableClock(t0);
    final PaymentRetryScheduler s = new PaymentRetryScheduler(clock, 4, Duration.ofSeconds(1), Duration.ofSeconds(5));

    @Test
    void backoffDoublesUntilTheCap() {
        assertThat(s.backoff(1)).isEqualTo(Duration.ofSeconds(1));
        assertThat(s.backoff(2)).isEqualTo(Duration.ofSeconds(2));
        assertThat(s.backoff(3)).isEqualTo(Duration.ofSeconds(4));
        assertThat(s.backoff(4)).isEqualTo(Duration.ofSeconds(5));
        assertThat(s.backoff(40)).isEqualTo(Duration.ofSeconds(5));   // no overflow
    }

    @Test
    void retriesUntilSuccessFollowingTheSchedule() {
        Map<String, Integer> calls = new HashMap<>();
        var flaky = (java.util.function.Function<String, PaymentRetryScheduler.Outcome>) id -> calls.merge(id, 1, Integer::sum) < 3 ? RETRYABLE_FAILURE : SUCCESS;
        assertThat(s.schedule("p1")).isTrue();
        assertThat(s.schedule("p1")).isFalse();                         // idempotent
        assertThat(s.runDue(flaky)).isEmpty();                          // attempt 1 fails
        assertThat(s.nextDue()).contains(t0.plusSeconds(1));
        clock.advance(Duration.ofMillis(999));
        assertThat(s.runDue(flaky)).isEmpty();
        assertThat(calls.get("p1")).isEqualTo(1);                       // not due yet: no call
        clock.advance(Duration.ofMillis(1));
        s.runDue(flaky);                                                // attempt 2 fails -> +2s
        clock.advance(Duration.ofSeconds(2));
        assertThat(s.runDue(flaky)).containsExactly("p1");              // attempt 3 succeeds
        assertThat(s.nextDue()).isEmpty();
    }

    @Test
    void failureInjection_exhaustedAndFatalGoToDeadLetter() {
        s.schedule("down");
        s.schedule("bad-iban");
        for (int i = 0; i < 10; i++) {
            s.runDue(id -> id.equals("bad-iban") ? FATAL : RETRYABLE_FAILURE);
            clock.advance(Duration.ofSeconds(5));
        }
        assertThat(s.deadLetters()).extracting(PaymentRetryScheduler.DeadLetter::paymentId).containsExactlyInAnyOrder("down", "bad-iban");
        assertThat(s.deadLetters()).filteredOn(d -> d.paymentId().equals("down")).singleElement().satisfies(d -> assertThat(d.attempts()).isEqualTo(4));
        assertThat(s.deadLetters()).filteredOn(d -> d.paymentId().equals("bad-iban")).singleElement().satisfies(d -> assertThat(d.attempts()).isEqualTo(1));
        s.schedule("thrower");
        s.runDue(id -> { throw new IllegalStateException("boom"); });  // exception = retryable, scheduler survives
        assertThat(s.nextDue()).isPresent();
    }
}
