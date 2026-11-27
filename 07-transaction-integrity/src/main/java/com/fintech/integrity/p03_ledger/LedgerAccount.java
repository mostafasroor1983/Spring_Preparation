package com.fintech.integrity.p03_ledger;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "ledger_accounts")
public class LedgerAccount {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private AccountType type;

    /** Cached running balance; the postings table is the source of truth (reconciliation checks both agree). */
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal balance = BigDecimal.ZERO.setScale(4);

    @Version
    private long version;

    protected LedgerAccount() {}

    public LedgerAccount(String code, AccountType type) {
        this.code = code;
        this.type = type;
    }

    /** Signed effect of a posting on this account's balance given its normal side. */
    public BigDecimal signedEffect(Direction direction, BigDecimal amount) {
        return direction == type.normalSide ? amount : amount.negate();
    }

    void apply(Direction direction, BigDecimal amount) {
        balance = balance.add(signedEffect(direction, amount)).setScale(4);
        if (type == AccountType.LIABILITY && code.startsWith("WALLET:") && balance.signum() < 0) {
            throw new InsufficientFundsException(code, balance.subtract(signedEffect(direction, amount)), amount);
        }
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public AccountType getType() { return type; }
    public BigDecimal getBalance() { return balance; }
}
