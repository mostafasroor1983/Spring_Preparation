package com.fintech.microservices.p02_payments.p02_client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Declarative HTTP client. {@code name} is a logical service id resolved by Spring Cloud LoadBalancer through the
 * DiscoveryClient (Eureka in EurekaDiscoveryTest, a static list in the other tests, Kubernetes in production).
 */
@FeignClient(name = "ledger-service", configuration = LedgerClientConfig.class)
public interface LedgerClient {

    record AccountDto(String accountId, String currency, BigDecimal balance) {}
    record TransactionDto(String id, BigDecimal amount, String description, Instant bookedAt) {}

    @GetMapping("/api/accounts/{id}")
    AccountDto account(@PathVariable("id") String id);

    @GetMapping("/api/accounts/{id}/transactions")
    List<TransactionDto> transactions(@PathVariable("id") String id);
}
