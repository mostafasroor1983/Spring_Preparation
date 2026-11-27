package com.fintech.integrity.p06_effects;

import com.fintech.integrity.p03_ledger.LedgerService;
import com.fintech.integrity.p03_ledger.PostingCommand;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * The transactional unit: claim the message id (persist + flush so a duplicate fails right here) and apply the
 * effect. A duplicate raises a constraint violation that rolls back THIS transaction entirely; the caller
 * ({@link EffectProcessor}) translates it into "already processed".
 */
@Service
public class EffectApplier {

    private final EntityManager em;
    private final LedgerService ledger;
    private final Clock clock;

    public EffectApplier(EntityManager em, LedgerService ledger, Clock clock) {
        this.em = em;
        this.ledger = ledger;
        this.clock = clock;
    }

    @Transactional
    public void applyOnce(EffectProcessor.PaymentReceived msg) {
        em.persist(new ProcessedMessage(msg.messageId(), Instant.now(clock)));
        em.flush();
        ledger.post("msg:" + msg.messageId(), "payment received " + msg.messageId(),
                List.of(PostingCommand.debit("CASH:PSP", msg.amount()), PostingCommand.credit(msg.wallet(), msg.amount())), "effect-processor");
    }
}
