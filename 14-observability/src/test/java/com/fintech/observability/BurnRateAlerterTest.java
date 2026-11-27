package com.fintech.observability;

import com.fintech.observability.p03_slo.BurnRateAlerter;
import com.fintech.observability.p03_slo.BurnRateAlerter.Level;
import com.fintech.observability.p03_slo.BurnRateAlerter.MinuteSample;
import com.fintech.observability.p03_slo.Slo;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BurnRateAlerterTest {

    final Slo slo = new Slo("payments-availability", 0.999, Duration.ofDays(30));
    final BurnRateAlerter alerter = new BurnRateAlerter(slo);

    /** minutes of traffic at 1,000 req/min with the given error rate */
    static List<MinuteSample> traffic(int minutes, double errorRate) {
        List<MinuteSample> s = new ArrayList<>();
        for (int i = 0; i < minutes; i++) s.add(new MinuteSample(Math.round(1000 * (1 - errorRate)), Math.round(1000 * errorRate)));
        return s;
    }

    @Test
    void errorBudgetArithmetic() {
        assertThat(slo.errorBudget()).isCloseTo(0.001, org.assertj.core.data.Offset.offset(1e-12));
        assertThat(slo.budgetAsDowntime()).isEqualTo(Duration.ofMinutes(43).plusSeconds(12));   // 43m12s per 30 days
        assertThat(slo.burnRate(999, 1)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9)); // exactly on budget
        assertThat(slo.burnRate(98, 2)).isCloseTo(20.0, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void healthyServiceDoesNotAlert() {
        assertThat(alerter.evaluate(traffic(24 * 60, 0.0005))).isEqualTo(Level.NONE);   // half the budget rate
    }

    @Test
    void fastBurnPages() {
        List<MinuteSample> s = traffic(6 * 60, 0.0005);
        s.addAll(traffic(60, 0.02));                                                   // 2 % errors = 20x burn for an hour
        assertThat(alerter.evaluate(s)).isEqualTo(Level.PAGE);
    }

    @Test
    void alertResetsQuicklyOnceTheIncidentIsFixedThanksToTheShortWindow() {
        List<MinuteSample> s = traffic(6 * 60, 0.0005);
        s.addAll(traffic(50, 0.03));                                                   // incident
        s.addAll(traffic(10, 0.0));                                                    // fixed 10 minutes ago
        assertThat(alerter.burnRate(s, 60)).isGreaterThan(14.4);                       // 1h window still "hot"
        assertThat(alerter.burnRate(s, 5)).isZero();                                   // 5m window clean
        assertThat(alerter.evaluate(s)).isNotEqualTo(Level.PAGE);                      // no page for a resolved incident
        // (a TICKET may remain: ~1.5 % of the monthly budget really was spent, someone should look at it tomorrow)
    }

    @Test
    void shortSpikeAloneDoesNotPage() {
        List<MinuteSample> s = traffic(6 * 60, 0.0);
        s.addAll(traffic(2, 0.2));                                                     // 2-minute blip at 20 %
        s.addAll(traffic(3, 0.0));
        assertThat(alerter.burnRate(s, 5)).isGreaterThan(14.4);
        assertThat(alerter.burnRate(s, 60)).isLessThan(14.4);                          // not significant over the hour
        assertThat(alerter.evaluate(s)).isNotEqualTo(Level.PAGE);                      // nobody is woken up for a blip
    }

    @Test
    void slowSustainedBurnOpensATicket() {
        List<MinuteSample> s = traffic(3 * 24 * 60, 0.0015);                           // 1.5x burn for 3 days
        assertThat(alerter.evaluate(s)).isEqualTo(Level.TICKET);
    }
}
