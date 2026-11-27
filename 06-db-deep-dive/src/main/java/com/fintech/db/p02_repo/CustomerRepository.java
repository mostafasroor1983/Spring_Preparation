package com.fintech.db.p02_repo;

import com.fintech.db.p01_domain.Customer;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    /** 1 query for customers + N for their accounts when iterated. */
    @Query("select c from Customer c order by c.id")
    List<Customer> findAllNaive();

    /** Single query with a join. Use `distinct` or Set semantics pre-Hibernate 6; H6 de-duplicates roots automatically. */
    @EntityGraph(attributePaths = "accounts")
    @Query("select c from Customer c order by c.id")
    List<Customer> findAllWithAccounts();
}
