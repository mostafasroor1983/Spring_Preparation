package com.fintech.security.p03_service;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;

/** Method-level security: ownership checks with SpEL, admin override. */
@Service
public class AccountService {

    private final Map<String, BigDecimal> balances = Map.of(
            "teller", new BigDecimal("100.00"),
            "alice", new BigDecimal("2500.00"));

    @PreAuthorize("#owner == authentication.name or hasRole('ADMIN')")
    public BigDecimal balanceOf(String owner) {
        return balances.getOrDefault(owner, BigDecimal.ZERO);
    }

    @PreAuthorize("hasRole('ADMIN')")
    public String freezeAccount(String owner) {
        return "FROZEN:" + owner;
    }
}
