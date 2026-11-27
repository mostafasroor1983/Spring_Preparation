package com.fintech.rest.p04_web;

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
    /** Domain -> wire. Mapping lives in the web layer, so the domain never depends on HTTP types. */
    public static PaymentResponse from(com.fintech.rest.p02_domain.Payment p) {
        return new PaymentResponse(p.id(), p.debtorAccount(), p.creditorAccount(), p.amount(), p.currency(), p.reference(),
                p.status(), p.createdAt());
    }
}
