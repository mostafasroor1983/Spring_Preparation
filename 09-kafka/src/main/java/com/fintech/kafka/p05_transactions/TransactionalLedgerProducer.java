package com.fintech.kafka.p05_transactions;

import com.fintech.kafka.p01_model.PaymentEvent;
import com.fintech.kafka.p01_model.Topics;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Kafka transactions: both records become visible atomically (to read_committed consumers) or not at all.
 * The transactional producer can also commit the consumer offsets in the same transaction (consume-transform-produce).
 * Note: Kafka EOS covers Kafka-to-Kafka only. A database write inside this block is NOT part of the Kafka
 * transaction; for DB + Kafka atomicity use the outbox pattern (module 10).
 */
@Service
public class TransactionalLedgerProducer {

    private final KafkaTemplate<String, Object> txTemplate;

    /** @Qualifier is required: the plain template is @Primary and would otherwise win type-based injection. */
    public TransactionalLedgerProducer(@Qualifier("transactionalKafkaTemplate") KafkaTemplate<String, Object> transactionalKafkaTemplate) {
        this.txTemplate = transactionalKafkaTemplate;
    }

    public String transfer(String fromAccount, String toAccount, BigDecimal amount, boolean failAfterDebit) {
        String paymentId = UUID.randomUUID().toString();
        txTemplate.executeInTransaction(ops -> {
            ops.send(Topics.LEDGER_DEBITS, fromAccount, new PaymentEvent(paymentId, fromAccount, amount, PaymentEvent.Type.DEBIT, 0));
            ops.flush(); // the debit is physically in the log (uncommitted) before the "crash" below
            if (failAfterDebit) {
                throw new IllegalStateException("crash between debit and credit"); // transaction aborted
            }
            ops.send(Topics.LEDGER_CREDITS, toAccount, new PaymentEvent(paymentId, toAccount, amount, PaymentEvent.Type.CREDIT, 0));
            return null;
        });
        return paymentId;
    }
}
