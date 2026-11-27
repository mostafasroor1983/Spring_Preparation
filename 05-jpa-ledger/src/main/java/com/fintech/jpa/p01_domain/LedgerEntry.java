package com.fintech.jpa.p01_domain;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Append-only journal line. {@code @Immutable} makes Hibernate ignore any state change (no UPDATE is generated),
 * all columns are {@code updatable=false}, and the DB has no UPDATE grant for the app role in production.
 * Corrections are new, reversing entries; history is never rewritten (auditors and regulators insist).
 */
@Entity
@Immutable
@Table(name = "ledger_entries")
public class LedgerEntry {

    public enum Type { DEBIT, CREDIT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, updatable = false, length = 6)
    private Type type;

    @Column(nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal balanceAfter;

    @Column(nullable = false, updatable = false, length = 64)
    private String reference;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {}

    public LedgerEntry(Long accountId, Type type, BigDecimal amount, BigDecimal balanceAfter, String reference, Instant createdAt) {
        this.accountId = accountId;
        this.type = type;
        this.amount = amount.setScale(4);
        this.balanceAfter = balanceAfter.setScale(4);
        this.reference = reference;
        this.createdAt = createdAt;
    }

    /** Exists only to prove in a test that mutation is ignored. Real code has no setters at all. */
    void tamperAmountForTest(BigDecimal amount) { this.amount = amount; }

    public Long getId() { return id; }
    public Long getAccountId() { return accountId; }
    public Type getType() { return type; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getBalanceAfter() { return balanceAfter; }
    public String getReference() { return reference; }
    public Instant getCreatedAt() { return createdAt; }
}
