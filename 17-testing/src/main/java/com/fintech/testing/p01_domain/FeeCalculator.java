package com.fintech.testing.p01_domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Pure function: the cheapest, fastest kind of test. 0.29 % + 0.20, min 0.50, max 25.00, banker's rounding. */
public final class FeeCalculator {
    private static final BigDecimal RATE = new BigDecimal("0.0029");
    private static final BigDecimal FIXED = new BigDecimal("0.20");
    private static final BigDecimal MIN = new BigDecimal("0.50");
    private static final BigDecimal MAX = new BigDecimal("25.00");

    private FeeCalculator() {}

    public static BigDecimal fee(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("amount must be > 0");
        BigDecimal raw = amount.multiply(RATE).add(FIXED).setScale(2, RoundingMode.HALF_EVEN);
        return raw.max(MIN).min(MAX);
    }
}
