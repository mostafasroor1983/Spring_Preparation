package com.fintech.systemdesign.p01_capacity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class CapacityEstimatorTest {

    @Test
    void classicNumbers() {
        var e = CapacityEstimator.estimate(new CapacityEstimator.Spec(86_400_000, 3, 1_000, 1, 1));
        assertThat(e.avgTps()).isEqualTo(1_000);
        assertThat(e.peakTps()).isEqualTo(3_000);
        assertThat(e.storageTb()).isCloseTo(31.536, within(1e-9));           // 86.4 GB/day x 365
        assertThat(e.writeMbPerSecPeak()).isCloseTo(3.0, within(1e-9));
        assertThat(e.peakTpsText()).isEqualTo("3,000");
    }

    @Test
    void littlesLawSizesPools() {
        assertThat(CapacityEstimator.concurrency(2_000, 0.050)).isEqualTo(100);  // 2k TPS at 50 ms = 100 in flight
        assertThat(CapacityEstimator.concurrency(1, 0.001)).isEqualTo(1);
    }

    @Test
    void availabilityInSeriesAndParallel() {
        double chain = CapacityEstimator.seriesAvailability(0.9999, 0.9995, 0.999);  // gateway, service, PSP
        assertThat(chain).isCloseTo(0.99840, within(1e-5));                          // worse than any single hop
        assertThat(CapacityEstimator.parallelAvailability(0.99, 3)).isCloseTo(0.999999, within(1e-9)); // three independent AZs
    }
}
