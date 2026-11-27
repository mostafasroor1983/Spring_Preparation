package com.fintech.integrity.p06_effects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "processed_messages")
public class ProcessedMessage {
    @Id @Column(name = "message_id", length = 64) private String messageId;
    @Column(name = "processed_at", nullable = false) private Instant processedAt;

    protected ProcessedMessage() {}
    public ProcessedMessage(String messageId, Instant processedAt) { this.messageId = messageId; this.processedAt = processedAt; }
}
