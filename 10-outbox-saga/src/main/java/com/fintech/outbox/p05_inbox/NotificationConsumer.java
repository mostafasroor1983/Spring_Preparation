package com.fintech.outbox.p05_inbox;

import com.fintech.outbox.p01_broker.Message;
import com.fintech.outbox.p01_broker.MessageBroker;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Idempotent consumer: inbox insert + side effect in one transaction. A redelivered message hits the primary key
 * and the whole transaction (including the effect) is skipped. Side effects that are not transactional (email,
 * HTTP call) should be made idempotent on the receiving side or recorded first, then sent, then confirmed.
 */
@Component
public class NotificationConsumer {

    public static final String CONSUMER = "notification-service";

    private final InboxRepository inbox;
    private final TransactionTemplate tx;
    private final List<String> sentNotifications = new CopyOnWriteArrayList<>();
    private int deliveries = 0;

    public NotificationConsumer(InboxRepository inbox, TransactionTemplate tx, MessageBroker broker) {
        this.inbox = inbox;
        this.tx = tx;
        broker.subscribe("transfer.events", this::onMessage);
    }

    void onMessage(Message m) {
        deliveries++;
        tx.executeWithoutResult(s -> {
            if (!inbox.recordOnce(m.messageId(), CONSUMER)) {
                return; // duplicate: no effect
            }
            sentNotifications.add(m.type() + ":" + m.key());
        });
    }

    public List<String> sent() { return sentNotifications; }
    public int deliveries() { return deliveries; }
    public void reset() { sentNotifications.clear(); deliveries = 0; }
}
