package com.fintech.problems.p05_amortization;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** P05: annuity loan schedule; every row rounded to cents, the final payment absorbs the rounding drift. */
public final class AmortizationSchedule {
    private AmortizationSchedule() {}

    public record Row(int period, BigDecimal payment, BigDecimal interest, BigDecimal principal, BigDecimal balance) {}

    private static final MathContext MC = MathContext.DECIMAL128;

    public static BigDecimal monthlyPayment(BigDecimal principal, BigDecimal annualRate, int months) {
        if (months <= 0) throw new IllegalArgumentException("months must be > 0");
        if (annualRate.signum() == 0) return principal.divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_EVEN);
        BigDecimal r = annualRate.divide(BigDecimal.valueOf(12), MC);
        BigDecimal factor = BigDecimal.ONE.subtract(BigDecimal.ONE.add(r).pow(-months, MC), MC);
        return principal.multiply(r, MC).divide(factor, MC).setScale(2, RoundingMode.HALF_EVEN);
    }

    public static List<Row> schedule(BigDecimal principal, BigDecimal annualRate, int months) {
        BigDecimal payment = monthlyPayment(principal, annualRate, months);
        BigDecimal r = annualRate.divide(BigDecimal.valueOf(12), MC);
        BigDecimal balance = principal.setScale(2, RoundingMode.UNNECESSARY);
        List<Row> rows = new ArrayList<>(months);
        for (int k = 1; k <= months; k++) {
            BigDecimal interest = balance.multiply(r, MC).setScale(2, RoundingMode.HALF_EVEN);
            BigDecimal pay = k == months ? balance.add(interest) : payment;                    // last row clears the balance
            BigDecimal princ = pay.subtract(interest);
            balance = balance.subtract(princ);
            rows.add(new Row(k, pay, interest, princ, balance));
        }
        return rows;
    }
}
