package com.fintech.db.p01_domain;

import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "customers")
public class Customer {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    /** LAZY is the default for collections: touching it outside a fetch join costs one query per customer (N+1). */
    @OneToMany(mappedBy = "customer", fetch = FetchType.LAZY)
    private List<Account> accounts = new ArrayList<>();

    protected Customer() {}
    public Customer(String name) { this.name = name; }

    public Long getId() { return id; }
    public String getName() { return name; }
    public List<Account> getAccounts() { return accounts; }
}
