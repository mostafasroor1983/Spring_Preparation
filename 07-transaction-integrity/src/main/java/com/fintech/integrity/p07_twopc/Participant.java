package com.fintech.integrity.p07_twopc;

import java.math.BigDecimal;

/** A resource manager in XA terms: one bank's account database. */
public interface Participant {
    enum State { IDLE, PREPARED, COMMITTED, ABORTED }

    String name();
    boolean prepare(String txId, BigDecimal delta);   // vote: true = yes (and hold locks), false = no
    void commit(String txId);
    void rollback(String txId);
    State state(String txId);
    BigDecimal balance();
}
