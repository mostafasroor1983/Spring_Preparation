package com.fintech.internals.p02_proxy;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/** Method validation is implemented by MethodValidationPostProcessor: yet another proxy. */
@Validated
public class ValidatedService {
    public BigDecimal fee(@NotNull @Positive BigDecimal amount) {
        return amount.multiply(new BigDecimal("0.01"));
    }
}
