package com.fintech.scaling.p04_tenancy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TenantAccountRepository extends JpaRepository<TenantAccount, Long> {
    List<TenantAccount> findByOwner(String owner);

    /**
     * Hibernate 6.3 applies the {@code @TenantId} filter to queries (JPQL, criteria, derived queries) but NOT to
     * {@code em.find()} by primary key. Guard by-id access explicitly, or use a query (`findByIdAndTenant`).
     */
    default Optional<TenantAccount> findByIdForCurrentTenant(Long id) {
        return findById(id).filter(a -> a.getTenant().equals(TenantContext.get()));
    }
}
