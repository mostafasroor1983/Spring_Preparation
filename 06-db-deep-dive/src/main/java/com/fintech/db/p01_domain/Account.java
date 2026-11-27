package com.fintech.db.p01_domain;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "accounts")
public class Account {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @Column(nullable = false, unique = true, length = 64)
    private String number;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal balance;

    @Version
    private long version;

    protected Account() {}

    public Account(Customer customer, String number, BigDecimal balance) {
        this.customer = customer;
        this.number = number;
        this.balance = balance.setScale(4);
    }

    public void debit(BigDecimal amount) {
        if (balance.compareTo(amount) < 0) throw new IllegalStateException("insufficient funds on " + number);
        balance = balance.subtract(amount).setScale(4);
    }

    public void credit(BigDecimal amount) { balance = balance.add(amount).setScale(4); }

    public Long getId() { return id; }
    public String getNumber() { return number; }
    public BigDecimal getBalance() { return balance; }
    public long getVersion() { return version; }
    public Customer getCustomer() { return customer; }
}
