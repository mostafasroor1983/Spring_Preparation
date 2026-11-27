package com.fintech.testing.p02_persistence;

import com.fintech.testing.p01_domain.Payment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, String> {
    Optional<Payment> findByIdempotencyKey(String key);

    @Query("select coalesce(sum(p.amount), 0) from Payment p where p.debtor = :debtor and p.createdAt >= :since and p.status <> com.fintech.testing.p01_domain.Payment$Status.REJECTED")
    BigDecimal totalSince(String debtor, Instant since);
}
