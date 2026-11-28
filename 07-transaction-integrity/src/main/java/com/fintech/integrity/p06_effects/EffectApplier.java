package com.fintech.integrity.p06_effects;

import com.fintech.integrity.p03_ledger.LedgerService;
import com.fintech.integrity.p03_ledger.PostingCommand;
import com.fintech.integrity.p01_support.KeyClaims;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * The transactional unit: claim the message id and apply the effect in ONE transaction. The claim is an
 * insert-if-absent ({@link KeyClaims}; {@code ON CONFLICT DO NOTHING} on PostgreSQL): a redelivery (even a concurrent one, which waits for the first delivery's
 * transaction) inserts 0 rows and applies nothing. Duplicates are an expected outcome, so they are a return value,
 * not an exception: no rollback and no ERROR log per redelivery.
 */
@Service
public class EffectApplier {

    private final KeyClaims claims;
    private final LedgerService ledger;
    private final Clock clock;

    public EffectApplier(KeyClaims claims, LedgerService ledger, Clock clock) {
        this.claims = claims;
        this.ledger = ledger;
        this.clock = clock;
    }

    /** @return true if this call claimed the message and applied the effect, false if it was already processed. */
    @Transactional
    public boolean applyOnce(EffectProcessor.PaymentReceived msg) {
        boolean claimed = claims.insertIfAbsent("processed_messages", "message_id",
                Map.of("message_id", msg.messageId(), "processed_at", OffsetDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC)));
        if (!claimed) return false;          // a redelivery: the first delivery's transaction already committed the claim
        ledger.post("msg:" + msg.messageId(), "payment received " + msg.messageId(),
                List.of(PostingCommand.debit("CASH:PSP", msg.amount()), PostingCommand.credit(msg.wallet(), msg.amount())), "effect-processor");
        return true;
    }
}
