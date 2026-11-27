package com.fintech.rest.p02_domain;

import java.math.BigDecimal;

/** Command to create a payment, already validated at the edge. Built by the web layer from its request DTO. */
public record NewPayment(String debtorAccount, String creditorAccount, BigDecimal amount, String currency, String reference) {
}
