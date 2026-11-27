package com.fintech.kafka;

import com.fintech.kafka.p01_model.Topics;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;

/** Default run: in-JVM KRaft broker from spring-kafka-test. No Docker, ~5 s startup. */
@SpringBootTest
@EmbeddedKafka(partitions = Topics.PARTITIONS, kraft = true,
        topics = {Topics.PAYMENTS, Topics.PAYMENTS_DLT, Topics.LEDGER_DEBITS, Topics.LEDGER_CREDITS},
        brokerProperties = {"transaction.state.log.replication.factor=1", "transaction.state.log.min.isr=1", "offsets.topic.replication.factor=1"})
@DirtiesContext
class EmbeddedKafkaTest extends AbstractKafkaScenarios {
}
