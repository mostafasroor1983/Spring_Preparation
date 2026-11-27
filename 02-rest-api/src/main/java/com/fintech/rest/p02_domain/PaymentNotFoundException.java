package com.fintech.rest.p02_domain;

import java.util.UUID;

public class PaymentNotFoundException extends RuntimeException {
    private final UUID id;

    public PaymentNotFoundException(UUID id) {
        super("Payment " + id + " not found");
        this.id = id;
    }

    public UUID getId() {
        return id;
    }
}
