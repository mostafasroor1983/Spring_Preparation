package com.fintech.boot.p03_autoconfig;

import java.math.BigDecimal;

/** Port the auto-configuration supplies a default implementation for. */
public interface FraudChecker {
    enum Decision { APPROVE, REVIEW }

    Decision check(BigDecimal amount);

    String name();
}
