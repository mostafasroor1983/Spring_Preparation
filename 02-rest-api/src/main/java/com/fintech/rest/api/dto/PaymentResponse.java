package com.fintech.rest.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        String debtorAccount,
        String creditorAccount,
        BigDecimal amount,
        String currency,
        String reference,
        String status,
        Instant createdAt) {
}
