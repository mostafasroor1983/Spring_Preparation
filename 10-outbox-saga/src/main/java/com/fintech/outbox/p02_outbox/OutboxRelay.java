package com.fintech.outbox.p02_outbox;

import com.fintech.outbox.p01_broker.Message;
import com.fintech.outbox.p01_broker.MessageBroker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Polling publisher: read unpublished rows in seq order, publish, mark published. If the process dies between
 * publish and mark, the row is published again => at-least-once => consumers need the inbox.
 *
 * <p>Alternative: CDC (Debezium) tails the DB log and publishes outbox inserts itself (no polling, lower latency,
 * no load on the table); see {@code cdc/CdcOutboxRouter} for the envelope shape it produces.</p>
 */
@Component
public class OutboxRelay {

    private final OutboxRepository outbox;
    private final MessageBroker broker;
    private final int batchSize;
    private final AtomicBoolean crashAfterPublish = new AtomicBoolean();

    public OutboxRelay(OutboxRepository outbox, MessageBroker broker, @Value("${fintech.outbox.relay.batch-size:100}") int batchSize) {
        this.outbox = outbox;
        this.broker = broker;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${fintech.outbox.relay.fixed-delay-ms:500}")
    public void scheduledRun() {
        relayOnce();
    }

    /** @return number of rows published in this pass */
    public int relayOnce() {
        int n = 0;
        for (OutboxRepository.OutboxRow row : outbox.unpublished(batchSize)) {
            broker.publish(new Message(row.id(), topicFor(row.aggregateType()), row.eventType(), row.aggregateId(), row.payload()));
            if (crashAfterPublish.compareAndSet(true, false)) {
                throw new IllegalStateException("relay crashed after publish, before markPublished"); // failure injection
            }
            outbox.markPublished(row.id());
            n++;
        }
        return n;
    }

    public void crashOnceAfterNextPublish() { crashAfterPublish.set(true); }

    static String topicFor(String aggregateType) { return aggregateType.toLowerCase() + ".events"; }
}
