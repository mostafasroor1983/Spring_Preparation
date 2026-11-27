package com.fintech.outbox.p01_broker;

/** Envelope every subscriber receives. {@code messageId} is the outbox id: stable across redeliveries. */
public record Message(String messageId, String topic, String type, String key, String payload) {}
