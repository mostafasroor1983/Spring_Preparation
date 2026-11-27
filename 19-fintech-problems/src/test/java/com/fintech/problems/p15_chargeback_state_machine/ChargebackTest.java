package com.fintech.problems.p15_chargeback_state_machine;

import com.fintech.problems.MutableClock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static com.fintech.problems.p15_chargeback_state_machine.Chargeback.State.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChargebackTest {

    final MutableClock clock = new MutableClock(Instant.parse("2025-06-01T09:00:00Z"));

    @Test
    void merchantRepresentsAndWinsThroughPreArbitration() {
        var cb = new Chargeback("cb-1", new BigDecimal("80.00"), clock);
        assertThat(cb.merchantBalanceDelta()).isEqualByComparingTo("-80.00");
        cb.represent("merchant", "signed delivery receipt");
        cb.escalate("issuer");
        cb.decide(true, "network");
        assertThat(cb.state()).isEqualTo(WON);
        assertThat(cb.merchantBalanceDelta()).isEqualByComparingTo("0.00");
        assertThat(cb.history()).extracting(Chargeback.Transition::to).containsExactly(RECEIVED, REPRESENTED, PRE_ARBITRATION, WON);
        assertThat(cb.isFinal()).isTrue();
    }

    @Test
    void lostDisputeKeepsTheDebit() {
        var cb = new Chargeback("cb-2", new BigDecimal("80.00"), clock);
        cb.represent("merchant", "tracking number");
        cb.decide(false, "issuer");
        assertThat(cb.merchantBalanceDelta()).isEqualByComparingTo("-80.00");
    }

    @Test
    void illegalTransitionsAndMissingEvidenceAreRejected() {
        var cb = new Chargeback("cb-3", BigDecimal.TEN, clock);
        assertThatThrownBy(() -> cb.decide(true, "x")).isInstanceOf(IllegalStateException.class);  // cannot win without representing
        assertThatThrownBy(() -> cb.represent("m", " ")).isInstanceOf(IllegalArgumentException.class);
        cb.accept("merchant");
        assertThatThrownBy(() -> cb.represent("m", "too late")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void deadlineAutoAcceptsAndBlocksLateRepresentment() {
        var cb = new Chargeback("cb-4", BigDecimal.TEN, clock);
        clock.advance(Duration.ofDays(6));
        assertThat(cb.expireIfOverdue()).isFalse();
        clock.advance(Duration.ofDays(2));
        assertThatThrownBy(() -> cb.represent("m", "evidence")).hasMessageContaining("window closed");
        assertThat(cb.expireIfOverdue()).isTrue();
        assertThat(cb.state()).isEqualTo(ACCEPTED);
        assertThat(cb.history().get(1).actor()).isEqualTo("system:deadline");
    }
}
