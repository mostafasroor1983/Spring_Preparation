package com.fintech.kafka.p04_consumer;

import com.fintech.kafka.p01_model.PaymentEvent;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Business logic without a broker: keep the slow integration tests for the messaging semantics only. */
class PaymentConsumerUnitTest {

    private final PaymentConsumer consumer = new PaymentConsumer();

    @Test
    void recordsSequencePerAccount() {
        consumer.process(new PaymentEvent("p1", "ACC-1", BigDecimal.ONE, PaymentEvent.Type.CREDIT, 1), 0);
        consumer.process(new PaymentEvent("p2", "ACC-1", BigDecimal.ONE, PaymentEvent.Type.CREDIT, 2), 0);
        assertThat(consumer.processed("ACC-1")).containsExactly(1L, 2L);
        assertThat(consumer.partitionOf("ACC-1")).isZero();
    }

    @Test
    void nonPositiveAmountIsAPoisonPill() {
        assertThatThrownBy(() -> consumer.process(new PaymentEvent("p3", "ACC-1", BigDecimal.ZERO, PaymentEvent.Type.DEBIT, 1), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
