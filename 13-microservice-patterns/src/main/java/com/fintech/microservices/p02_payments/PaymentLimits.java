package com.fintech.microservices.p02_payments;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/** Externalised configuration: value comes from payments.yml locally, from the config server in a real deployment. */
@ConfigurationProperties(prefix = "fintech.payments")
public record PaymentLimits(BigDecimal maxAmount) {}
