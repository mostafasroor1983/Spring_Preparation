package com.fintech.outbox.p04_cdc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.outbox.p01_broker.Message;

import java.util.Optional;

/**
 * What Debezium's "outbox event router" does: it tails the database log (WAL / binlog), sees INSERTs into the outbox
 * table as change events, and turns each into a message on {@code <aggregate_type>.events} keyed by aggregate id.
 * Updates/deletes of outbox rows are ignored (the table is append-only; a retention job deletes old rows).
 *
 * <p>Compared with the polling relay: no polling load, sub-second latency, ordering by log position, but one more
 * moving part (Kafka Connect + connector) and WAL retention to manage.</p>
 */
public final class CdcOutboxRouter {

    private final ObjectMapper json;

    public CdcOutboxRouter(ObjectMapper json) { this.json = json; }

    /** @param debeziumEnvelope a Debezium change event (payload with op/before/after/source). */
    public Optional<Message> route(String debeziumEnvelope) {
        try {
            JsonNode payload = json.readTree(debeziumEnvelope).path("payload");
            if (!"c".equals(payload.path("op").asText())) return Optional.empty();            // only inserts
            if (!"outbox".equals(payload.path("source").path("table").asText())) return Optional.empty();
            JsonNode after = payload.path("after");
            String aggregateType = after.path("aggregate_type").asText();
            return Optional.of(new Message(after.path("id").asText(), aggregateType.toLowerCase() + ".events",
                    after.path("event_type").asText(), after.path("aggregate_id").asText(), after.path("payload").asText()));
        } catch (Exception e) {
            throw new IllegalArgumentException("bad CDC envelope", e);
        }
    }
}
