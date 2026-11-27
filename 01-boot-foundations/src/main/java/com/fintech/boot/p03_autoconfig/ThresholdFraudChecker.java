package com.fintech.boot.p03_autoconfig;

import java.math.BigDecimal;

public class ThresholdFraudChecker implements FraudChecker {

    private final BigDecimal threshold;

    public ThresholdFraudChecker(BigDecimal threshold) {
        this.threshold = threshold;
    }

    @Override
    public Decision check(BigDecimal amount) {
        return amount.compareTo(threshold) >= 0 ? Decision.REVIEW : Decision.APPROVE;
    }

    @Override
    public String name() {
        return "threshold";
    }
}
