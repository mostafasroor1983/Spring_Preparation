package com.fintech.integrity.p07_twopc;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Textbook 2PC. Phase 1: every participant votes. Phase 2: commit if all yes, else rollback.
 * {@code crashAfterPrepare} simulates the coordinator dying between the phases: participants stay PREPARED
 * (holding locks) until the coordinator recovers from its log, which is the blocking problem of 2PC.
 */
public class TwoPhaseCoordinator {

    public enum Outcome { COMMITTED, ROLLED_BACK, IN_DOUBT }

    private final boolean crashAfterPrepare;

    public TwoPhaseCoordinator(boolean crashAfterPrepare) {
        this.crashAfterPrepare = crashAfterPrepare;
    }

    public Outcome run(String txId, Map<Participant, BigDecimal> deltas) {
        Map<Participant, Boolean> votes = new LinkedHashMap<>();
        boolean allYes = true;
        for (var e : deltas.entrySet()) {
            boolean yes = e.getKey().prepare(txId, e.getValue());
            votes.put(e.getKey(), yes);
            if (!yes) { allYes = false; break; }  // no point asking the rest
        }
        if (allYes && crashAfterPrepare) {
            return Outcome.IN_DOUBT;             // decision never reaches participants
        }
        for (var e : votes.entrySet()) {
            if (allYes) e.getKey().commit(txId); else e.getKey().rollback(txId);
        }
        return allYes ? Outcome.COMMITTED : Outcome.ROLLED_BACK;
    }
}
