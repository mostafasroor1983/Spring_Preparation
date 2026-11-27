package com.fintech.problems.p04_interest_accrual;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static com.fintech.problems.p04_interest_accrual.InterestCalculator.DayCount.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InterestCalculatorTest {

    final BigDecimal p = new BigDecimal("10000.00"), r = new BigDecimal("0.05");
    final LocalDate jan1 = LocalDate.of(2025, 1, 1), feb1 = LocalDate.of(2025, 2, 1);

    @Test
    void conventionsGiveDifferentAnswersForTheSamePeriod() {
        assertThat(InterestCalculator.simple(p, r, jan1, feb1, ACT_365)).isEqualByComparingTo("42.47");   // 31/365
        assertThat(InterestCalculator.simple(p, r, jan1, feb1, ACT_360)).isEqualByComparingTo("43.06");   // 31/360: money-market
        assertThat(InterestCalculator.simple(p, r, jan1, feb1, THIRTY_360)).isEqualByComparingTo("41.67"); // 30/360
    }

    @Test
    void thirty360TreatsMonthEndsUniformly() {
        assertThat(THIRTY_360.days(LocalDate.of(2025, 1, 31), LocalDate.of(2025, 3, 1))).isEqualTo(31);
        assertThat(THIRTY_360.days(LocalDate.of(2025, 1, 30), LocalDate.of(2025, 3, 31))).isEqualTo(60);
        assertThat(ACT_365.days(LocalDate.of(2024, 2, 28), LocalDate.of(2024, 3, 1))).isEqualTo(2);       // leap day counted
    }

    @Test
    void dailyCompoundingBeatsSimpleSlightly() {
        BigDecimal compound = InterestCalculator.compoundDaily(new BigDecimal("1000.00"), new BigDecimal("0.0365"), 365, ACT_365);
        assertThat(compound).isEqualByComparingTo("1037.17");                                            // (1.0001)^365
        BigDecimal simple = new BigDecimal("1000.00").add(InterestCalculator.simple(new BigDecimal("1000.00"), new BigDecimal("0.0365"), jan1, jan1.plusDays(365), ACT_365));
        assertThat(compound).isGreaterThan(simple);
    }

    @Test
    void invalidPeriod() {
        assertThatThrownBy(() -> InterestCalculator.simple(p, r, feb1, jan1, ACT_365)).isInstanceOf(IllegalArgumentException.class);
        assertThat(InterestCalculator.simple(p, r, jan1, jan1, ACT_365)).isEqualByComparingTo("0.00");
    }
}
