package com.fintech.integrity.p05_idempotency;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "idempotency_keys")
public class IdempotencyRecord {
    public enum Status { IN_PROGRESS, COMPLETED }

    @Id @Column(name = "idem_key", length = 128) private String key;
    @Column(name = "request_hash", nullable = false, length = 64) private String requestHash;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private Status status;
    @Column(name = "response_body", length = 4000) private String responseBody;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "owner_token", nullable = false, length = 36) private String ownerToken;
    @Column(name = "reserved_at", nullable = false) private Instant reservedAt;

    protected IdempotencyRecord() {}

    IdempotencyRecord(String key, String requestHash, String ownerToken, Instant now) {
        this.key = key; this.requestHash = requestHash; this.status = Status.IN_PROGRESS;
        this.ownerToken = ownerToken; this.createdAt = now; this.reservedAt = now;
    }

    public String getKey() { return key; }
    public String getRequestHash() { return requestHash; }
    public Status getStatus() { return status; }
    public String getResponseBody() { return responseBody; }
    public String getOwnerToken() { return ownerToken; }
    public Instant getReservedAt() { return reservedAt; }
}
