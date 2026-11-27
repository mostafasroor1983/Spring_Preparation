package com.fintech.outbox.p03_domain;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;

@Repository
public class AccountRepository {
    private final JdbcTemplate jdbc;

    public AccountRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void create(String id, BigDecimal balance) {
        jdbc.update("merge into accounts(id, balance, reserved) key(id) values (?,?,0)", id, balance);
    }

    public BigDecimal balance(String id) { return jdbc.queryForObject("select balance from accounts where id = ?", BigDecimal.class, id); }
    public BigDecimal reserved(String id) { return jdbc.queryForObject("select reserved from accounts where id = ?", BigDecimal.class, id); }

    /** Reserve = move from available to reserved; fails if insufficient (atomic SQL, no lost update). */
    public boolean reserve(String id, BigDecimal amount) {
        return jdbc.update("update accounts set balance = balance - ?, reserved = reserved + ? where id = ? and balance >= ?", amount, amount, id, amount) == 1;
    }

    public void release(String id, BigDecimal amount) {
        jdbc.update("update accounts set balance = balance + ?, reserved = reserved - ? where id = ? and reserved >= ?", amount, amount, id, amount);
    }

    public void consumeReservation(String id, BigDecimal amount) {
        jdbc.update("update accounts set reserved = reserved - ? where id = ? and reserved >= ?", amount, id, amount);
    }

    public boolean credit(String id, BigDecimal amount) {
        return jdbc.update("update accounts set balance = balance + ? where id = ?", amount, id) == 1;
    }
}
