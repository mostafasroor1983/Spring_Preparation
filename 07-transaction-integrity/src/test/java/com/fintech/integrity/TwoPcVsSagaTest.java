package com.fintech.integrity;

import com.fintech.integrity.p07_twopc.InMemoryAccountParticipant;
import com.fintech.integrity.p07_twopc.Participant;
import com.fintech.integrity.p07_twopc.SagaOrchestrator;
import com.fintech.integrity.p07_twopc.TwoPhaseCoordinator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Pure unit tests: no Spring. The point is the behaviour under failure, not the plumbing. */
class TwoPcVsSagaTest {

    @Test
    void twoPhaseCommitIsAtomicAcrossParticipantsWhenAllVoteYes() {
        var bankA = new InMemoryAccountParticipant("A", new BigDecimal("100"), false);
        var bankB = new InMemoryAccountParticipant("B", new BigDecimal("0"), false);
        var outcome = new TwoPhaseCoordinator(false).run("tx1", deltas(bankA, "-40", bankB, "40"));
        assertThat(outcome).isEqualTo(TwoPhaseCoordinator.Outcome.COMMITTED);
        assertThat(bankA.balance()).isEqualByComparingTo("60");
        assertThat(bankB.balance()).isEqualByComparingTo("40");
    }

    @Test
    void twoPhaseCommitRollsBackEveryoneIfAnyParticipantVotesNo() {
        var bankA = new InMemoryAccountParticipant("A", new BigDecimal("100"), false);
        var bankB = new InMemoryAccountParticipant("B", new BigDecimal("0"), true); // down / refuses
        var outcome = new TwoPhaseCoordinator(false).run("tx2", deltas(bankA, "-40", bankB, "40"));
        assertThat(outcome).isEqualTo(TwoPhaseCoordinator.Outcome.ROLLED_BACK);
        assertThat(bankA.balance()).isEqualByComparingTo("100");
        assertThat(bankA.state("tx2")).isEqualTo(Participant.State.ABORTED);
        assertThat(bankA.holdsLocks()).isFalse();
    }

    @Test
    void failureInjection_coordinatorCrashAfterPrepareLeavesParticipantsBlockedHoldingLocks() {
        var bankA = new InMemoryAccountParticipant("A", new BigDecimal("100"), false);
        var bankB = new InMemoryAccountParticipant("B", new BigDecimal("0"), false);
        var outcome = new TwoPhaseCoordinator(true).run("tx3", deltas(bankA, "-40", bankB, "40"));
        assertThat(outcome).isEqualTo(TwoPhaseCoordinator.Outcome.IN_DOUBT);
        assertThat(bankA.state("tx3")).isEqualTo(Participant.State.PREPARED);
        assertThat(bankA.holdsLocks()).isTrue();   // nobody can touch these rows until the coordinator recovers
        assertThat(bankB.holdsLocks()).isTrue();   // this is why 2PC is avoided across services / the internet
    }

    @Test
    void sagaCompensatesCompletedStepsInReverseOrderOnFailure() {
        AtomicInteger walletA = new AtomicInteger(100), walletB = new AtomicInteger(0), ledgerFee = new AtomicInteger(0);
        var saga = new SagaOrchestrator();
        var result = saga.run(List.of(
                new SagaOrchestrator.Step("debit-A", () -> walletA.addAndGet(-40), () -> walletA.addAndGet(40)),
                new SagaOrchestrator.Step("credit-B", () -> walletB.addAndGet(40), () -> walletB.addAndGet(-40)),
                new SagaOrchestrator.Step("charge-fee", () -> { throw new IllegalStateException("fee service down"); }, () -> ledgerFee.set(0))
        ));
        assertThat(result.success()).isFalse();
        assertThat(result.failedStep()).isEqualTo("charge-fee");
        assertThat(result.executed()).containsExactly("debit-A", "credit-B");
        assertThat(result.compensated()).containsExactly("credit-B", "debit-A");   // reverse order
        assertThat(walletA.get()).isEqualTo(100);
        assertThat(walletB.get()).isEqualTo(0);
        // Between step 2 and compensation, B's +40 was briefly visible: sagas trade isolation for availability.
    }

    @Test
    void sagaSucceedsWithoutCompensationWhenAllStepsPass() {
        AtomicInteger a = new AtomicInteger(10);
        var result = new SagaOrchestrator().run(List.of(
                new SagaOrchestrator.Step("s1", a::incrementAndGet, a::decrementAndGet),
                new SagaOrchestrator.Step("s2", a::incrementAndGet, a::decrementAndGet)));
        assertThat(result.success()).isTrue();
        assertThat(result.compensated()).isEmpty();
        assertThat(a.get()).isEqualTo(12);
    }

    private static Map<Participant, BigDecimal> deltas(Participant p1, String d1, Participant p2, String d2) {
        Map<Participant, BigDecimal> m = new LinkedHashMap<>();
        m.put(p1, new BigDecimal(d1));
        m.put(p2, new BigDecimal(d2));
        return m;
    }
}
