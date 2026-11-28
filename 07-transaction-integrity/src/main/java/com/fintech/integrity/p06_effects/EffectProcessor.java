package com.fintech.integrity.p06_effects;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * "Exactly-once" is really at-least-once delivery + idempotent effect. The consumer records the message id in the
 * SAME transaction as the effect; the primary key makes a second delivery fail before it can duplicate the effect.
 * Works regardless of broker (Kafka, SQS, Rabbit) and survives consumer crashes between effect and ack.
 *
 * <p>Duplicates are detected with {@code INSERT ... ON CONFLICT DO NOTHING} inside the transaction (see
 * {@link EffectApplier}), not by catching a constraint violation. The older pattern, catching the duplicate-key
 * exception, only works OUTSIDE the transactional method (inside it the transaction is already rollback-only and fails
 * at commit with UnexpectedRollbackException), costs a rollback and logs an ERROR for every redelivery.</p>
 */
@Service
public class EffectProcessor {

    public record PaymentReceived(String messageId, String wallet, BigDecimal amount) {}

    private final ProcessedMessageRepository processed;
    private final EffectApplier applier;

    public EffectProcessor(ProcessedMessageRepository processed, EffectApplier applier) {
        this.processed = processed;
        this.applier = applier;
    }

    /** @return true if the effect was applied by this call, false if it was a duplicate. */
    public boolean handle(PaymentReceived msg) {
        if (processed.existsById(msg.messageId())) {
            return false;                       // cheap pre-check; not sufficient alone under concurrency
        }
        return applier.applyOnce(msg);          // false = a (possibly concurrent) redelivery lost the claim
    }
}
