package com.fintech.problems.p15_chargeback_state_machine;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * P15: card dispute (chargeback) lifecycle as an explicit state machine with deadlines and money effects.
 * Illegal transitions throw; every transition is recorded (audit); the merchant's provisional debit is
 * reversed only when the dispute is won.
 */
public class Chargeback {

    public enum State { RECEIVED, ACCEPTED, REPRESENTED, PRE_ARBITRATION, WON, LOST }
    public record Transition(State from, State to, Instant at, String actor) {}

    private static final Map<State, Set<State>> ALLOWED = Map.of(
            State.RECEIVED, EnumSet.of(State.ACCEPTED, State.REPRESENTED),
            State.REPRESENTED, EnumSet.of(State.WON, State.LOST, State.PRE_ARBITRATION),
            State.PRE_ARBITRATION, EnumSet.of(State.WON, State.LOST),
            State.ACCEPTED, EnumSet.noneOf(State.class),
            State.WON, EnumSet.noneOf(State.class),
            State.LOST, EnumSet.noneOf(State.class));

    static final Duration RESPONSE_WINDOW = Duration.ofDays(7);

    private final String id;
    private final BigDecimal amount;
    private final Clock clock;
    private final Instant receivedAt;
    private State state = State.RECEIVED;
    private BigDecimal merchantBalanceDelta;
    private final List<Transition> history = new ArrayList<>();

    public Chargeback(String id, BigDecimal amount, Clock clock) {
        this.id = id;
        this.amount = amount;
        this.clock = clock;
        this.receivedAt = Instant.now(clock);
        this.merchantBalanceDelta = amount.negate();                 // funds pulled from the merchant immediately
        history.add(new Transition(null, State.RECEIVED, receivedAt, "network"));
    }

    public void accept(String actor) { move(State.ACCEPTED, actor); }

    public void represent(String actor, String evidence) {
        if (evidence == null || evidence.isBlank()) throw new IllegalArgumentException("representment needs evidence");
        if (Instant.now(clock).isAfter(receivedAt.plus(RESPONSE_WINDOW))) throw new IllegalStateException("response window closed");
        move(State.REPRESENTED, actor);
    }

    public void escalate(String actor) { move(State.PRE_ARBITRATION, actor); }

    public void decide(boolean merchantWins, String actor) {
        move(merchantWins ? State.WON : State.LOST, actor);
        if (merchantWins) merchantBalanceDelta = merchantBalanceDelta.add(amount);   // reverse the provisional debit
    }

    /** Called by a scheduled job: silence past the deadline means the merchant accepted the loss. */
    public boolean expireIfOverdue() {
        if (state == State.RECEIVED && Instant.now(clock).isAfter(receivedAt.plus(RESPONSE_WINDOW))) {
            move(State.ACCEPTED, "system:deadline");
            return true;
        }
        return false;
    }

    private void move(State to, String actor) {
        if (!ALLOWED.get(state).contains(to)) throw new IllegalStateException("illegal transition " + state + " -> " + to + " for " + id);
        history.add(new Transition(state, to, Instant.now(clock), actor));
        state = to;
    }

    public State state() { return state; }
    public BigDecimal merchantBalanceDelta() { return merchantBalanceDelta; }
    public List<Transition> history() { return List.copyOf(history); }
    public boolean isFinal() { return ALLOWED.get(state).isEmpty(); }
}
