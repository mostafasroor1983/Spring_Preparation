package com.fintech.microservices.p02_payments.p01_domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;

/** The payments bounded context's own model. Neither the legacy core nor the ledger DTO leak into it. */
public record Account(String id, Currency currency, BigDecimal balance, Status status, LocalDate openedOn, String source) {
    public enum Status { ACTIVE, FROZEN, CLOSED }
}
