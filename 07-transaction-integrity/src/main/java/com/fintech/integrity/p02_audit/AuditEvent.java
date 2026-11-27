package com.fintech.integrity.p02_audit;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/** Append-only, hash-chained: each row's hash covers its content and the previous row's hash. */
@Entity
@Immutable
@Table(name = "audit_events")
public class AuditEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "entity_type", nullable = false, updatable = false, length = 40) private String entityType;
    @Column(name = "entity_id", nullable = false, updatable = false, length = 64) private String entityId;
    @Column(nullable = false, updatable = false, length = 40) private String action;
    @Column(nullable = false, updatable = false, length = 64) private String actor;
    @Column(nullable = false, updatable = false, length = 4000) private String payload;
    @Column(name = "prev_hash", nullable = false, updatable = false, length = 64) private String prevHash;
    @Column(nullable = false, updatable = false, length = 64) private String hash;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    protected AuditEvent() {}

    AuditEvent(String entityType, String entityId, String action, String actor, String payload, String prevHash, String hash, Instant createdAt) {
        this.entityType = entityType; this.entityId = entityId; this.action = action; this.actor = actor;
        this.payload = payload; this.prevHash = prevHash; this.hash = hash; this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getEntityType() { return entityType; }
    public String getEntityId() { return entityId; }
    public String getAction() { return action; }
    public String getActor() { return actor; }
    public String getPayload() { return payload; }
    public String getPrevHash() { return prevHash; }
    public String getHash() { return hash; }
    public Instant getCreatedAt() { return createdAt; }
}
