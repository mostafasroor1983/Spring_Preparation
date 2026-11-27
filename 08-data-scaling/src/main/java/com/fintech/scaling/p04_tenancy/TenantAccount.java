package com.fintech.scaling.p04_tenancy;

import jakarta.persistence.*;
import org.hibernate.annotations.TenantId;

import java.math.BigDecimal;

@Entity
@Table(name = "tenant_accounts")
public class TenantAccount {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @TenantId
    @Column(nullable = false, length = 40)
    private String tenant;

    @Column(nullable = false, length = 100)
    private String owner;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal balance;

    protected TenantAccount() {}
    public TenantAccount(String owner, BigDecimal balance) { this.owner = owner; this.balance = balance; }

    public Long getId() { return id; }
    public String getTenant() { return tenant; }
    public String getOwner() { return owner; }
    public BigDecimal getBalance() { return balance; }
}
