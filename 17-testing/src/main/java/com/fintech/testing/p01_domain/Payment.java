package com.fintech.testing.p01_domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payments")
public class Payment {
    public enum Status { ACCEPTED, PENDING, REJECTED, SETTLED }

    @Id private String id;
    @Column(name = "idempotency_key", nullable = false, unique = true) private String idempotencyKey;
    @Column(nullable = false) private String debtor;
    @Column(nullable = false, precision = 19, scale = 4) private BigDecimal amount;
    @Column(nullable = false, precision = 19, scale = 4) private BigDecimal fee;
    @Column(nullable = false, length = 3) private String currency;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Version private long version;

    protected Payment() {}

    public Payment(String id, String idempotencyKey, String debtor, BigDecimal amount, BigDecimal fee, String currency, Status status, Instant createdAt) {
        this.id = id; this.idempotencyKey = idempotencyKey; this.debtor = debtor; this.amount = amount; this.fee = fee;
        this.currency = currency; this.status = status; this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getDebtor() { return debtor; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getFee() { return fee; }
    public String getCurrency() { return currency; }
    public Status getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
