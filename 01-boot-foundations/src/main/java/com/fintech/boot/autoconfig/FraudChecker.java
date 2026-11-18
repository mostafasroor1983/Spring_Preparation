package com.fintech.boot.autoconfig;

import java.math.BigDecimal;

/** Port the auto-configuration supplies a default implementation for. */
public interface FraudChecker {
    enum Decision { APPROVE, REVIEW }

    Decision check(BigDecimal amount);

    String name();
}
