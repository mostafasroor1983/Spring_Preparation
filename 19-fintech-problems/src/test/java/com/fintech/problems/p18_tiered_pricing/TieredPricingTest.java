package com.fintech.problems.p18_tiered_pricing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.fintech.problems.p18_tiered_pricing.TieredPricing.STANDARD;
import static org.assertj.core.api.Assertions.assertThat;

class TieredPricingTest {

    @ParameterizedTest
    @CsvSource({
            "0,        0.00,    0.00",
            "5000,     75.00,   75.00",
            "10000,    150.00,  150.00",
            "50000,    550.00,  500.00",
            "100000,   1050.00, 1000.00",
            "200000,   1550.00, 1000.00"})
    void bothModels(String vol, String marginal, String volume) {
        assertThat(TieredPricing.marginal(new BigDecimal(vol), STANDARD)).isEqualByComparingTo(marginal);
        assertThat(TieredPricing.volume(new BigDecimal(vol), STANDARD)).isEqualByComparingTo(volume);
    }

    @Test
    void volumePricingHasACliffMarginalDoesNot() {
        BigDecimal justBelow = new BigDecimal("10000"), justAbove = new BigDecimal("10001");
        assertThat(TieredPricing.volume(justAbove, STANDARD)).isLessThan(TieredPricing.volume(justBelow, STANDARD)); // 100.01 < 150.00
        assertThat(TieredPricing.marginal(justAbove, STANDARD)).isGreaterThan(TieredPricing.marginal(justBelow, STANDARD));
    }
}
