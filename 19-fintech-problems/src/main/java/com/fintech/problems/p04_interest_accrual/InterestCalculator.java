package com.fintech.problems.p04_interest_accrual;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** P04: interest accrual with day-count conventions and daily compounding. */
public final class InterestCalculator {
    private InterestCalculator() {}

    public enum DayCount {
        ACT_365, ACT_360, THIRTY_360;

        long days(LocalDate start, LocalDate end) {
            if (this != THIRTY_360) return ChronoUnit.DAYS.between(start, end);
            int d1 = Math.min(start.getDayOfMonth(), 30);
            int d2 = end.getDayOfMonth() == 31 && d1 == 30 ? 30 : end.getDayOfMonth();   // 30/360 US (bond basis), simplified
            return 360L * (end.getYear() - start.getYear()) + 30L * (end.getMonthValue() - start.getMonthValue()) + (d2 - d1);
        }

        int basis() { return this == ACT_365 ? 365 : 360; }
    }

    private static final MathContext MC = MathContext.DECIMAL128;

    /** Simple interest for [start, end): principal * rate * days / basis, rounded to cents once at the end. */
    public static BigDecimal simple(BigDecimal principal, BigDecimal annualRate, LocalDate start, LocalDate end, DayCount dc) {
        if (end.isBefore(start)) throw new IllegalArgumentException("end before start");
        BigDecimal days = BigDecimal.valueOf(dc.days(start, end));
        return principal.multiply(annualRate, MC).multiply(days, MC).divide(BigDecimal.valueOf(dc.basis()), MC).setScale(2, RoundingMode.HALF_EVEN);
    }

    /** Daily compounding over n days: principal * (1 + r/basis)^n. */
    public static BigDecimal compoundDaily(BigDecimal principal, BigDecimal annualRate, int days, DayCount dc) {
        BigDecimal daily = BigDecimal.ONE.add(annualRate.divide(BigDecimal.valueOf(dc.basis()), MC), MC);
        return principal.multiply(daily.pow(days, MC), MC).setScale(2, RoundingMode.HALF_EVEN);
    }
}
