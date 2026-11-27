package com.fintech.outbox.p03_domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.outbox.p02_outbox.OutboxRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

/** Business write + outbox row in ONE transaction: the event exists iff the state change exists. */
@Service
public class TransferService {

    public record TransferRequested(String transferId, String from, String to, BigDecimal amount) {}

    private final JdbcTemplate jdbc;
    private final OutboxRepository outbox;
    private final ObjectMapper json;

    public TransferService(JdbcTemplate jdbc, OutboxRepository outbox, ObjectMapper json) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.json = json;
    }

    @Transactional
    public String requestTransfer(String transferId, String from, String to, BigDecimal amount, boolean failAfterInsert) {
        jdbc.update("insert into transfers(id, from_acc, to_acc, amount, status) values (?,?,?,?,?)", transferId, from, to, amount, "REQUESTED");
        String eventId = outbox.append("Transfer", transferId, "TransferRequested", write(new TransferRequested(transferId, from, to, amount)));
        if (failAfterInsert) throw new IllegalStateException("business failure after insert"); // both rows roll back
        return eventId;
    }

    @Transactional
    public void setStatus(String transferId, String status) {
        jdbc.update("update transfers set status = ? where id = ?", status, transferId);
    }

    public String status(String transferId) {
        return jdbc.queryForObject("select status from transfers where id = ?", String.class, transferId);
    }

    public int count(String transferId) {
        return jdbc.queryForObject("select count(*) from transfers where id = ?", Integer.class, transferId);
    }

    private String write(Object o) {
        try { return json.writeValueAsString(o); } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
