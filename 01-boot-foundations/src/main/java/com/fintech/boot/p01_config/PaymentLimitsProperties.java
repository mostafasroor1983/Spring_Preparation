package com.fintech.boot.p01_config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.Currency;

/**
 * Type-safe, validated configuration. Money is always {@link BigDecimal}; the application refuses to start if
 * a limit is missing or non-positive (fail fast beats discovering a {@code null} limit at 3am).
 *
 * <p>Java records work with {@code @ConfigurationProperties} since Boot 2.6 (constructor binding is implicit when
 * there is a single constructor).</p>
 */
@Validated
@ConfigurationProperties(prefix = "fintech.limits")
public record PaymentLimitsProperties(
        @NotNull @Positive BigDecimal perTransaction,
        @NotNull @Positive BigDecimal dailyPerCustomer,
        @NotNull Currency currency) {
}
