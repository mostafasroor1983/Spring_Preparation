package com.fintech.scaling.eventsourcing;

public class ConcurrencyException extends RuntimeException {
    public ConcurrencyException(String aggregateId, long expectedVersion) {
        super("Stream " + aggregateId + " moved past version " + expectedVersion);
    }
}
