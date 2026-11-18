package com.fintech.rest.service;

import com.fintech.rest.api.dto.CreatePaymentRequest;
import com.fintech.rest.api.dto.PaymentResponse;
import com.fintech.rest.error.BusinessRuleException;
import com.fintech.rest.error.PaymentNotFoundException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory service so this module stays focused on the HTTP layer. Idempotency is by client-supplied key:
 * same key -> same payment, no duplicate side effects (see module 07 for the persistent version).
 */
@Service
public class PaymentService {

    private final Map<UUID, PaymentResponse> payments = new ConcurrentHashMap<>();
    private final Map<String, UUID> idempotencyKeys = new ConcurrentHashMap<>();
    private final Clock clock;

    public PaymentService(Clock clock) {
        this.clock = clock;
    }

    public PaymentResponse create(CreatePaymentRequest request, String idempotencyKey) {
        if (request.debtorAccount().equals(request.creditorAccount())) {
            throw new BusinessRuleException("SAME_ACCOUNT", "Debtor and creditor accounts must differ");
        }
        UUID id = idempotencyKeys.computeIfAbsent(idempotencyKey, k -> {
            UUID newId = UUID.randomUUID();
            payments.put(newId, new PaymentResponse(newId, request.debtorAccount(), request.creditorAccount(),
                    request.amount().setScale(4), request.currency().toUpperCase(), request.reference(),
                    "ACCEPTED", Instant.now(clock)));
            return newId;
        });
        return payments.get(id);
    }

    public PaymentResponse get(UUID id) {
        PaymentResponse p = payments.get(id);
        if (p == null) {
            throw new PaymentNotFoundException(id);
        }
        return p;
    }
}
