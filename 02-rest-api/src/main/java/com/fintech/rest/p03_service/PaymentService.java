package com.fintech.rest.p03_service;

import com.fintech.rest.p02_domain.BusinessRuleException;
import com.fintech.rest.p02_domain.NewPayment;
import com.fintech.rest.p02_domain.Payment;
import com.fintech.rest.p02_domain.PaymentNotFoundException;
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

    private final Map<UUID, Payment> payments = new ConcurrentHashMap<>();
    private final Map<String, UUID> idempotencyKeys = new ConcurrentHashMap<>();
    private final Clock clock;

    public PaymentService(Clock clock) {
        this.clock = clock;
    }

    public Payment create(NewPayment request, String idempotencyKey) {
        if (request.debtorAccount().equals(request.creditorAccount())) {
            throw new BusinessRuleException("SAME_ACCOUNT", "Debtor and creditor accounts must differ");
        }
        UUID id = idempotencyKeys.computeIfAbsent(idempotencyKey, k -> {
            UUID newId = UUID.randomUUID();
            payments.put(newId, new Payment(newId, request.debtorAccount(), request.creditorAccount(),
                    request.amount().setScale(4), request.currency().toUpperCase(), request.reference(),
                    "ACCEPTED", Instant.now(clock)));
            return newId;
        });
        return payments.get(id);
    }

    public Payment get(UUID id) {
        Payment p = payments.get(id);
        if (p == null) {
            throw new PaymentNotFoundException(id);
        }
        return p;
    }
}
