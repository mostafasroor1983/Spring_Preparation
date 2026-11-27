package com.fintech.jpa.p01_domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Mutable aggregate root guarded by optimistic locking. {@code @Version} makes every UPDATE
 * {@code ... where id=? and version=?}; a stale write affects 0 rows and Hibernate throws
 * {@link org.hibernate.StaleObjectStateException} -> Spring {@code ObjectOptimisticLockingFailureException}.
 */
@Entity
@Table(name = "accounts")
public class Account {

    public enum Status { ACTIVE, FROZEN, CLOSED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_number", nullable = false, updatable = false, length = 34)
    private String accountNumber;

    @Column(nullable = false, updatable = false, length = 3) // ddl-auto=validate caught a char(3) vs varchar mismatch here once: that is the point of validate
    private String currency;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal balance;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.ACTIVE;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private Instant createdAt;

    protected Account() {} // JPA

    public Account(String accountNumber, String currency, BigDecimal openingBalance) {
        this.accountNumber = accountNumber;
        this.currency = currency;
        this.balance = openingBalance.setScale(4);
    }

    public void credit(BigDecimal amount) {
        requirePositive(amount);
        requireActive();
        this.balance = this.balance.add(amount).setScale(4);
    }

    public void debit(BigDecimal amount) {
        requirePositive(amount);
        requireActive();
        if (balance.compareTo(amount) < 0) {
            throw new InsufficientFundsException(accountNumber, balance, amount);
        }
        this.balance = this.balance.subtract(amount).setScale(4);
    }

    public void freeze() { this.status = Status.FROZEN; }

    private void requireActive() {
        if (status != Status.ACTIVE) throw new IllegalStateException("Account " + accountNumber + " is " + status);
    }

    private static void requirePositive(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("amount must be > 0");
    }

    public Long getId() { return id; }
    public String getAccountNumber() { return accountNumber; }
    public String getCurrency() { return currency; }
    public BigDecimal getBalance() { return balance; }
    public Status getStatus() { return status; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
}
