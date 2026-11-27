package com.fintech.jpa.p02_repo;

import com.fintech.jpa.p01_domain.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    List<LedgerEntry> findByAccountIdOrderByIdAsc(Long accountId);

    /** Reconciliation: sum(credits) - sum(debits) must equal the account balance minus opening balance. */
    @Query("""
            select coalesce(sum(case when e.type = com.fintech.jpa.p01_domain.LedgerEntry$Type.CREDIT then e.amount else -e.amount end), 0)
            from LedgerEntry e where e.accountId = :accountId
            """)
    BigDecimal netMovement(Long accountId);
}
