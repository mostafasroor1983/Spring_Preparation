package com.fintech.resilience.psp;

import java.math.BigDecimal;

/** The flaky downstream: a payment service provider. */
public interface PspClient {
    record Authorization(String pspRef, String status) {}

    Authorization authorize(String paymentId, BigDecimal amount);
}
