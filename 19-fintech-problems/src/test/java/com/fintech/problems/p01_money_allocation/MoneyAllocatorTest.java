package com.fintech.problems.p01_money_allocation;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyAllocatorTest {

    static BigDecimal sum(List<BigDecimal> l) { return l.stream().reduce(BigDecimal.ZERO, BigDecimal::add); }

    @Test
    void splitsEvenlyAndGivesTheExtraCentToTheFirstParties() {
        assertThat(MoneyAllocator.split(new BigDecimal("100.00"), 3, 2)).extracting(BigDecimal::toPlainString).containsExactly("33.34", "33.33", "33.33");
        assertThat(MoneyAllocator.split(new BigDecimal("0.05"), 3, 2)).extracting(BigDecimal::toPlainString).containsExactly("0.02", "0.02", "0.01");
    }

    @Test
    void allocatesByRatioUsingLargestRemainder() {
        // 70/30 of 0.05: raw 3.5 and 1.5 cents -> tie on remainder -> first party gets it
        assertThat(MoneyAllocator.allocate(new BigDecimal("0.05"), List.of(70, 30), 2)).extracting(BigDecimal::toPlainString).containsExactly("0.04", "0.01");
        // 1/6, 2/6, 3/6 of 10.00: 1.666, 3.333, 5.000 -> remainders favour the 1.666
        assertThat(MoneyAllocator.allocate(new BigDecimal("10.00"), List.of(1, 2, 3), 2)).extracting(BigDecimal::toPlainString).containsExactly("1.67", "3.33", "5.00");
    }

    @Test
    void edgeCases() {
        assertThat(MoneyAllocator.split(new BigDecimal("-10.00"), 3, 2)).extracting(BigDecimal::toPlainString).containsExactly("-3.34", "-3.33", "-3.33"); // refunds
        assertThat(MoneyAllocator.allocate(new BigDecimal("1000"), List.of(1, 0, 1), 0)).extracting(BigDecimal::toPlainString).containsExactly("500", "0", "500"); // JPY
        assertThatThrownBy(() -> MoneyAllocator.split(new BigDecimal("1.005"), 2, 2)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> MoneyAllocator.allocate(BigDecimal.TEN, List.of(0, 0), 2)).isInstanceOf(IllegalArgumentException.class);
    }

    @RepeatedTest(300)
    void neverLosesOrCreatesACent() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        BigDecimal total = BigDecimal.valueOf(r.nextLong(-1_000_000_00L, 1_000_000_00L), 2);
        List<Integer> ratios = IntStream.range(0, r.nextInt(1, 12)).mapToObj(i -> r.nextInt(0, 100)).toList();
        if (ratios.stream().mapToInt(Integer::intValue).sum() == 0) return;
        List<BigDecimal> parts = MoneyAllocator.allocate(total, ratios, 2);
        assertThat(sum(parts)).isEqualByComparingTo(total);
        assertThat(parts).allMatch(p -> p.scale() == 2);
    }
}
