package com.fintech.problems.p05_amortization;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AmortizationScheduleTest {

    static BigDecimal sum(List<AmortizationSchedule.Row> rows, java.util.function.Function<AmortizationSchedule.Row, BigDecimal> f) {
        return rows.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void thirtyYearMortgage() {
        assertThat(AmortizationSchedule.monthlyPayment(new BigDecimal("100000.00"), new BigDecimal("0.06"), 360)).isEqualByComparingTo("599.55");
        var rows = AmortizationSchedule.schedule(new BigDecimal("100000.00"), new BigDecimal("0.06"), 360);
        assertThat(rows).hasSize(360);
        assertThat(rows.get(0).interest()).isEqualByComparingTo("500.00");
        assertThat(rows.get(0).principal()).isEqualByComparingTo("99.55");
        assertThat(rows.get(359).balance()).isEqualByComparingTo("0.00");                       // fully repaid, exactly
        assertThat(sum(rows, AmortizationSchedule.Row::principal)).isEqualByComparingTo("100000.00");
        assertThat(sum(rows, AmortizationSchedule.Row::payment)).isEqualByComparingTo(sum(rows, AmortizationSchedule.Row::principal).add(sum(rows, AmortizationSchedule.Row::interest)));
        assertThat(rows.get(359).payment().subtract(new BigDecimal("599.55")).abs()).isLessThan(new BigDecimal("1.00")); // drift is cents
    }

    @Test
    void zeroRateAndShortLoan() {
        var zero = AmortizationSchedule.schedule(new BigDecimal("1000.00"), BigDecimal.ZERO, 3);
        assertThat(zero).extracting(r -> r.payment().toPlainString()).containsExactly("333.33", "333.33", "333.34");
        assertThat(zero.get(2).balance()).isEqualByComparingTo("0");
        var one = AmortizationSchedule.schedule(new BigDecimal("1000.00"), new BigDecimal("0.12"), 1);
        assertThat(one.get(0).payment()).isEqualByComparingTo("1010.00");
    }
}
