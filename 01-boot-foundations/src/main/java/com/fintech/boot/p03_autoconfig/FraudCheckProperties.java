package com.fintech.boot.p03_autoconfig;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

@ConfigurationProperties(prefix = "fintech.fraud")
public record FraudCheckProperties(boolean enabled, BigDecimal reviewThreshold) {
    public FraudCheckProperties {
        if (reviewThreshold == null) {
            reviewThreshold = new BigDecimal("10000.00");
        }
    }
}
