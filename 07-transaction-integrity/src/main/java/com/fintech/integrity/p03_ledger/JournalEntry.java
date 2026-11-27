package com.fintech.integrity.p03_ledger;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * One business event = one journal with >= 2 postings whose debits equal credits. The invariant is enforced in
 * {@link #balanced()} before anything is persisted, and the whole aggregate is immutable afterwards.
 */
@Entity
@Immutable
@Table(name = "journal_entries")
public class JournalEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "idempotency_key", nullable = false, unique = true, updatable = false, length = 128)
    private String idempotencyKey;

    @Column(nullable = false, updatable = false, length = 200)
    private String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "journal", cascade = CascadeType.PERSIST, fetch = FetchType.LAZY)
    private List<Posting> postings = new ArrayList<>();

    protected JournalEntry() {}

    public JournalEntry(String idempotencyKey, String description, Instant createdAt) {
        this.idempotencyKey = idempotencyKey;
        this.description = description;
        this.createdAt = createdAt;
    }

    public JournalEntry debit(LedgerAccount account, BigDecimal amount) { return add(account, Direction.DEBIT, amount); }
    public JournalEntry credit(LedgerAccount account, BigDecimal amount) { return add(account, Direction.CREDIT, amount); }

    private JournalEntry add(LedgerAccount account, Direction direction, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("posting amount must be > 0");
        postings.add(new Posting(this, account.getId(), direction, amount));
        return this;
    }

    public void balanced() {
        BigDecimal debits = sum(Direction.DEBIT), credits = sum(Direction.CREDIT);
        if (postings.size() < 2 || debits.compareTo(credits) != 0) throw new UnbalancedJournalException(debits, credits);
    }

    private BigDecimal sum(Direction d) {
        return postings.stream().filter(p -> p.getDirection() == d).map(Posting::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public Long getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getDescription() { return description; }
    public List<Posting> getPostings() { return List.copyOf(postings); }
}
