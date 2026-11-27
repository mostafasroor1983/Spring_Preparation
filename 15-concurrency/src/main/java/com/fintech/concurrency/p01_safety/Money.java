package com.fintech.concurrency.p01_safety;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Objects;

/**
 * Immutable value object: final fields, no setters, operations return new instances. Immutable objects are
 * thread-safe by construction and safely publishable without locks (final-field semantics of the JMM).
 */
public final class Money {
    private final BigDecimal amount;
    private final Currency currency;

    public Money(BigDecimal amount, Currency currency) {
        this.amount = Objects.requireNonNull(amount).setScale(currency.getDefaultFractionDigits(), java.math.RoundingMode.UNNECESSARY);
        this.currency = currency;
    }

    public Money plus(Money other) {
        if (!currency.equals(other.currency)) throw new IllegalArgumentException("currency mismatch");
        return new Money(amount.add(other.amount), currency);
    }

    public BigDecimal amount() { return amount; }
    public Currency currency() { return currency; }

    @Override public boolean equals(Object o) { return o instanceof Money m && m.amount.equals(amount) && m.currency.equals(currency); }
    @Override public int hashCode() { return Objects.hash(amount, currency); }
    @Override public String toString() { return currency + " " + amount.toPlainString(); }
}
