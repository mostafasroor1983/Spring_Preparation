package com.fintech.db.p02_repo;

import com.fintech.db.p01_domain.Account;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByNumber(String number);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    Optional<Account> lockById(@Param("id") Long id);

    /** Atomic in-database arithmetic: immune to lost updates without any lock held across statements. */
    @Modifying
    @Query("update Account a set a.balance = a.balance + :delta, a.version = a.version + 1 where a.id = :id")
    int addToBalance(@Param("id") Long id, @Param("delta") BigDecimal delta);
}
