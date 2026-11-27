package com.fintech.cicd.p02_release;

import com.fintech.cicd.p02_release.CanaryGate.Decision;
import com.fintech.cicd.p02_release.CanaryGate.Metrics;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CanaryGateTest {

    final CanaryGate gate = new CanaryGate(0.002, 1.20, 500);
    final Metrics baseline = new Metrics(100_000, 100, 200, 0);    // 0.1 % errors, p99 200 ms

    @Test
    void healthyCanaryIsPromoted() {
        assertThat(gate.evaluate(baseline, new Metrics(10_000, 15, 210, 0))).isEqualTo(Decision.PROMOTE);
    }

    @Test
    void failureInjection_errorRegressionRollsBack() {
        assertThat(gate.evaluate(baseline, new Metrics(10_000, 40, 200, 0))).isEqualTo(Decision.ROLLBACK); // 0.4 % vs 0.1 %
    }

    @Test
    void failureInjection_latencyRegressionRollsBack() {
        assertThat(gate.evaluate(baseline, new Metrics(10_000, 10, 260, 0))).isEqualTo(Decision.ROLLBACK); // +30 %
    }

    @Test
    void failureInjection_anyReconciliationBreakRollsBackImmediately() {
        assertThat(gate.evaluate(baseline, new Metrics(50, 0, 100, 1))).isEqualTo(Decision.ROLLBACK);     // even before min traffic
    }

    @Test
    void notEnoughTrafficWaits() {
        assertThat(gate.evaluate(baseline, new Metrics(499, 0, 100, 0))).isEqualTo(Decision.WAIT);
    }

    @Test
    void zeroBaselineLatencyDoesNotDivideByZero() {
        assertThat(gate.evaluate(new Metrics(0, 0, 0, 0), new Metrics(1_000, 0, 50, 0))).isEqualTo(Decision.PROMOTE);
    }
}
