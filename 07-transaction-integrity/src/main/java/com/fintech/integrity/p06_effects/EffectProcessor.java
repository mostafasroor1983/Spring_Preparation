package com.fintech.integrity.p06_effects;

import com.fintech.integrity.p01_support.DuplicateKeys;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * "Exactly-once" is really at-least-once delivery + idempotent effect. The consumer records the message id in the
 * SAME transaction as the effect; the primary key makes a second delivery fail before it can duplicate the effect.
 * Works regardless of broker (Kafka, SQS, Rabbit) and survives consumer crashes between effect and ack.
 *
 * <p>This facade is deliberately NOT transactional: the duplicate-key exception must escape the transactional
 * method so that transaction rolls back, and only then is it translated into {@code false}. Catching it inside the
 * transaction would leave a rollback-only transaction that fails at commit with UnexpectedRollbackException.</p>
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
        try {
            applier.applyOnce(msg);
            return true;
        } catch (RuntimeException e) {
            if (!DuplicateKeys.isDuplicateKey(e)) throw e;
            return false;                       // lost the race: the other delivery's transaction won
        }
    }
}
