package com.fintech.testing.p01_domain;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Layer 1: pure unit tests. Milliseconds, no Spring. Table-driven + property-style. */
class FeeCalculatorTest {

    @ParameterizedTest(name = "fee({0}) = {1}")
    @CsvSource({
            "1.00,      0.50",    // minimum
            "100.00,    0.50",    // 0.29 + 0.20 = 0.49 -> minimum
            "200.00,    0.78",
            "1000.00,   3.10",
            "8551.72,   25.00",   // 24.999... -> rounds to 25.00
            "1000000,   25.00"    // maximum
    })
    void feeSchedule(String amount, String expected) {
        assertThat(FeeCalculator.fee(new BigDecimal(amount))).isEqualByComparingTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "-0.01"})
    void rejectsNonPositive(String amount) {
        assertThatThrownBy(() -> FeeCalculator.fee(new BigDecimal(amount))).isInstanceOf(IllegalArgumentException.class);
    }

    @RepeatedTest(200)
    void propertiesHoldForRandomAmounts() {
        BigDecimal amount = BigDecimal.valueOf(ThreadLocalRandom.current().nextLong(1, 100_000_000), 2);
        BigDecimal fee = FeeCalculator.fee(amount);
        assertThat(fee.scale()).isEqualTo(2);                                    // always cents
        assertThat(fee).isBetween(new BigDecimal("0.50"), new BigDecimal("25.00"));
        assertThat(FeeCalculator.fee(amount.add(BigDecimal.ONE))).isGreaterThanOrEqualTo(fee); // monotonic
    }
}
