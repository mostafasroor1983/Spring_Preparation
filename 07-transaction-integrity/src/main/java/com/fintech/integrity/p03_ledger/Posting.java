package com.fintech.integrity.p03_ledger;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;

@Entity
@Immutable
@Table(name = "postings")
public class Posting {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "journal_id", updatable = false)
    private JournalEntry journal;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 6)
    private Direction direction;

    @Column(nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    protected Posting() {}

    Posting(JournalEntry journal, Long accountId, Direction direction, BigDecimal amount) {
        this.journal = journal;
        this.accountId = accountId;
        this.direction = direction;
        this.amount = amount.setScale(4);
    }

    public Long getAccountId() { return accountId; }
    public Direction getDirection() { return direction; }
    public BigDecimal getAmount() { return amount; }
}
