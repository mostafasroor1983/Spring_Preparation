package com.fintech.rest.p02_domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * The domain view of a payment. It deliberately has the same fields as the wire DTO today, but the two evolve
 * independently: the service never sees HTTP types, and the API can change shape without touching the domain.
 */
public record Payment(
        UUID id,
        String debtorAccount,
        String creditorAccount,
        BigDecimal amount,
        String currency,
        String reference,
        String status,
        Instant createdAt) {
}
