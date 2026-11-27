package com.fintech.kafka.p01_model;

import java.math.BigDecimal;

/** The message. Key = accountId so all events of one account share a partition and therefore an order. */
public record PaymentEvent(String paymentId, String accountId, BigDecimal amount, Type type, long sequence) {
    public enum Type { DEBIT, CREDIT }
}
