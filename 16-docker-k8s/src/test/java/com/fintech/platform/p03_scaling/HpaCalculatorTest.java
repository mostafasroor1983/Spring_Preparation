package com.fintech.platform.p03_scaling;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HpaCalculatorTest {

    @Test
    void scalesProportionallyToTheMetricRatio() {
        assertThat(HpaCalculator.desiredReplicas(4, 130, 65, 3, 20)).isEqualTo(8);   // 2x CPU -> 2x pods
        assertThat(HpaCalculator.desiredReplicas(4, 100, 65, 3, 20)).isEqualTo(7);   // ceil(4 * 1.538)
        assertThat(HpaCalculator.desiredReplicas(10, 20, 65, 3, 20)).isEqualTo(4);   // ceil(3.08)
    }

    @Test
    void toleranceBandAvoidsNoise() {
        assertThat(HpaCalculator.desiredReplicas(5, 70, 65, 3, 20)).isEqualTo(5);    // 7.7 % off target: no change
    }

    @Test
    void clampedToMinAndMax() {
        assertThat(HpaCalculator.desiredReplicas(3, 5, 65, 3, 20)).isEqualTo(3);
        assertThat(HpaCalculator.desiredReplicas(15, 650, 65, 3, 20)).isEqualTo(20); // capped: protects the DB pool budget
    }

    @Test
    void scaleDownStabilizationUsesTheHighestRecentRecommendation() {
        assertThat(HpaCalculator.stabilizedScaleDown(new int[]{9, 4, 6, 4})).isEqualTo(9); // a brief dip does not shed pods
    }
}
