package com.fintech.outbox;

import com.fintech.outbox.p01_broker.MessageBroker;
import com.fintech.outbox.p04_cdc.CdcOutboxRouter;
import com.fintech.outbox.p03_domain.AccountRepository;
import com.fintech.outbox.p03_domain.TransferService;
import com.fintech.outbox.p05_inbox.NotificationConsumer;
import com.fintech.outbox.p02_outbox.OutboxRelay;
import com.fintech.outbox.p02_outbox.OutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class OutboxInboxTest {

    @Autowired TransferService transfers;
    @Autowired OutboxRepository outbox;
    @Autowired OutboxRelay relay;
    @Autowired MessageBroker broker;
    @Autowired NotificationConsumer notifications;
    @Autowired AccountRepository accounts;
    @Autowired ObjectMapper json;

    @BeforeEach
    void setup() {
        relay.relayOnce(); // drain anything left by other tests
        broker.reset();
        notifications.reset();
        accounts.create("A", new BigDecimal("100"));
        accounts.create("B", new BigDecimal("0"));
    }

    @Test
    void outboxRowIsWrittenAtomicallyWithTheBusinessChange() {
        String ok = "t-" + UUID.randomUUID(), bad = "t-" + UUID.randomUUID();
        int before = outbox.countAll();
        transfers.requestTransfer(ok, "A", "B", BigDecimal.TEN, false);
        assertThatThrownBy(() -> transfers.requestTransfer(bad, "A", "B", BigDecimal.TEN, true)).isInstanceOf(IllegalStateException.class);

        assertThat(transfers.count(ok)).isEqualTo(1);
        assertThat(transfers.count(bad)).isZero();           // no transfer...
        assertThat(outbox.countAll()).isEqualTo(before + 1); // ...and no orphan event (dual-write problem solved)
    }

    @Test
    void relayPublishesInSequenceOrderAndMarksRows() {
        String t1 = "t-" + UUID.randomUUID(), t2 = "t-" + UUID.randomUUID();
        transfers.requestTransfer(t1, "A", "B", BigDecimal.ONE, false);
        transfers.requestTransfer(t2, "A", "B", BigDecimal.ONE, false);
        assertThat(outbox.countUnpublished()).isEqualTo(2);

        assertThat(relay.relayOnce()).isEqualTo(2);
        assertThat(outbox.countUnpublished()).isZero();
        assertThat(broker.log()).extracting(m -> m.key()).containsExactly(t1, t2);
        assertThat(broker.log()).allMatch(m -> m.topic().equals("transfer.events") && m.type().equals("TransferRequested"));
        assertThat(notifications.sent()).containsExactly("TransferRequested:" + t1, "TransferRequested:" + t2);
    }

    @Test
    void failureInjection_relayCrashAfterPublishCausesRedeliveryWhichTheInboxDeduplicates() {
        String t = "t-" + UUID.randomUUID();
        transfers.requestTransfer(t, "A", "B", BigDecimal.ONE, false);

        relay.crashOnceAfterNextPublish();
        assertThatThrownBy(relay::relayOnce).hasMessageContaining("crashed");
        assertThat(outbox.countUnpublished()).isEqualTo(1);    // published but not marked => will be published again
        relay.relayOnce();                                      // "restart"
        assertThat(outbox.countUnpublished()).isZero();

        assertThat(broker.log()).hasSize(2);                    // at-least-once: the broker saw it twice
        assertThat(notifications.deliveries()).isEqualTo(2);
        assertThat(notifications.sent()).containsExactly("TransferRequested:" + t); // effect exactly once
    }

    @Test
    void failureInjection_brokerRedeliveryIsAlsoDeduplicated() {
        broker.duplicateEvery(1);                               // every message delivered twice
        String t = "t-" + UUID.randomUUID();
        transfers.requestTransfer(t, "A", "B", BigDecimal.ONE, false);
        relay.relayOnce();
        assertThat(notifications.deliveries()).isEqualTo(2);
        assertThat(notifications.sent()).containsExactly("TransferRequested:" + t);
    }

    @Test
    void cdcEnvelopeFromDebeziumIsRoutedLikeTheRelayWould() {
        String envelope = """
                {"payload": {"op": "c", "source": {"table": "outbox", "lsn": 12345},
                  "before": null,
                  "after": {"seq": 7, "id": "evt-1", "aggregate_type": "Transfer", "aggregate_id": "t-9",
                            "event_type": "TransferRequested", "payload": "{\\"transferId\\":\\"t-9\\"}"}}}
                """;
        var router = new CdcOutboxRouter(json);
        var msg = router.route(envelope).orElseThrow();
        assertThat(msg.topic()).isEqualTo("transfer.events");
        assertThat(msg.key()).isEqualTo("t-9");
        assertThat(msg.messageId()).isEqualTo("evt-1");

        String update = envelope.replace("\"op\": \"c\"", "\"op\": \"u\"");
        assertThat(router.route(update)).isEmpty();            // outbox updates/deletes (retention) are not events
    }
}
