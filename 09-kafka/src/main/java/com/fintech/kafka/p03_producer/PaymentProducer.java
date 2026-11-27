package com.fintech.kafka.p03_producer;

import com.fintech.kafka.p01_model.PaymentEvent;
import com.fintech.kafka.p01_model.Topics;

import org.apache.kafka.clients.producer.RecordMetadata;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class PaymentProducer {

    private final KafkaTemplate<String, Object> template;

    public PaymentProducer(KafkaTemplate<String, Object> template) {
        this.template = template;
    }

    /** Synchronous send: in a payment flow you want to know the broker acknowledged before you tell the client. */
    public RecordMetadata send(PaymentEvent event) {
        try {
            return template.send(Topics.PAYMENTS, event.accountId(), event).get(10, TimeUnit.SECONDS).getRecordMetadata();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("send failed", e);
        }
    }
}
