package com.fintech.outbox;

import com.fintech.outbox.p03_domain.AccountRepository;
import com.fintech.outbox.p03_domain.TransferService;
import com.fintech.outbox.p07_saga_choreography.ChoreographedTransferSaga;
import com.fintech.outbox.p06_saga_orchestration.SagaRepository;
import com.fintech.outbox.p06_saga_orchestration.TransferSagaOrchestrator;
import com.fintech.outbox.p06_saga_orchestration.TransferSagaOrchestrator.Outcome;
import com.fintech.outbox.p06_saga_orchestration.TransferSagaOrchestrator.TransferCommand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class SagaTest {

    @Autowired TransferSagaOrchestrator orchestrator;
    @Autowired ChoreographedTransferSaga choreography;
    @Autowired AccountRepository accounts;
    @Autowired TransferService transfers;
    @Autowired SagaRepository sagas;

    String from, to;

    @BeforeEach
    void fund() {
        from = "D-" + UUID.randomUUID().toString().substring(0, 6);
        to = "C-" + UUID.randomUUID().toString().substring(0, 6);
        accounts.create(from, new BigDecimal("100"));
        accounts.create(to, new BigDecimal("0"));
    }

    @AfterEach
    void reset() {
        orchestrator.failCreditStep(false);
        choreography.beneficiaryDown(false);
    }

    @Test
    void orchestrationHappyPath() {
        String id = "s-" + UUID.randomUUID();
        assertThat(orchestrator.start(new TransferCommand(id, from, to, new BigDecimal("40")))).isEqualTo(Outcome.COMPLETED);
        assertThat(accounts.balance(from)).isEqualByComparingTo("60");
        assertThat(accounts.reserved(from)).isEqualByComparingTo("0");
        assertThat(accounts.balance(to)).isEqualByComparingTo("40");
        assertThat(transfers.status(id)).isEqualTo("COMPLETED");
        assertThat(sagas.find(id).orElseThrow().state()).isEqualTo("COMPLETED");
        assertThat(orchestrator.resume(id)).isEqualTo(Outcome.COMPLETED); // idempotent resume
    }

    @Test
    void orchestrationCompensatesWhenAStepFails() {
        String id = "s-" + UUID.randomUUID();
        orchestrator.failCreditStep(true);
        assertThat(orchestrator.start(new TransferCommand(id, from, to, new BigDecimal("40")))).isEqualTo(Outcome.COMPENSATED);
        assertThat(accounts.balance(from)).isEqualByComparingTo("100");   // reservation released
        assertThat(accounts.reserved(from)).isEqualByComparingTo("0");
        assertThat(accounts.balance(to)).isEqualByComparingTo("0");
        assertThat(transfers.status(id)).isEqualTo("FAILED");
        assertThat(sagas.find(id).orElseThrow().state()).isEqualTo("FAILED");
    }

    @Test
    void orchestrationRejectsInsufficientFundsBeforeAnyCredit() {
        String id = "s-" + UUID.randomUUID();
        assertThat(orchestrator.start(new TransferCommand(id, from, to, new BigDecimal("500")))).isEqualTo(Outcome.COMPENSATED);
        assertThat(accounts.balance(from)).isEqualByComparingTo("100");
        assertThat(accounts.balance(to)).isEqualByComparingTo("0");
    }

    @Test
    void failureInjection_orchestratorCrashIsResumedFromPersistedState() {
        String id = "s-" + UUID.randomUUID();
        orchestrator.crashBeforeStep(1);                                  // after reserve, before credit
        assertThatThrownBy(() -> orchestrator.start(new TransferCommand(id, from, to, new BigDecimal("40")))).hasMessageContaining("crashed");

        // Mid-flight state is visible (the saga trade-off): money is reserved, nobody credited yet.
        assertThat(accounts.reserved(from)).isEqualByComparingTo("40");
        assertThat(accounts.balance(to)).isEqualByComparingTo("0");
        assertThat(sagas.find(id).orElseThrow()).satisfies(r -> { assertThat(r.state()).isEqualTo("RUNNING"); assertThat(r.currentStep()).isEqualTo(1); });

        // A recovery job (or another instance) resumes: step 0 is not repeated, steps 1..2 run.
        assertThat(orchestrator.resume(id)).isEqualTo(Outcome.COMPLETED);
        assertThat(accounts.balance(from)).isEqualByComparingTo("60");
        assertThat(accounts.reserved(from)).isEqualByComparingTo("0");
        assertThat(accounts.balance(to)).isEqualByComparingTo("40");
    }

    @Test
    void choreographyHappyPathEmitsTheExpectedEventChain() {
        String id = "c-" + UUID.randomUUID();
        choreography.requestTransfer(id, from, to, new BigDecimal("25"));
        assertThat(choreography.trace(id)).containsExactly("TransferRequested", "FundsReserved", "BeneficiaryCredited", "TransferCompleted");
        assertThat(accounts.balance(from)).isEqualByComparingTo("75");
        assertThat(accounts.balance(to)).isEqualByComparingTo("25");
        assertThat(transfers.status(id)).isEqualTo("COMPLETED");
    }

    @Test
    void failureInjection_choreographyCompensatesThroughEvents() {
        String id = "c-" + UUID.randomUUID();
        choreography.beneficiaryDown(true);
        choreography.requestTransfer(id, from, to, new BigDecimal("25"));
        assertThat(choreography.trace(id)).containsExactly("TransferRequested", "FundsReserved", "CreditFailed", "TransferFailed");
        assertThat(accounts.balance(from)).isEqualByComparingTo("100");
        assertThat(accounts.reserved(from)).isEqualByComparingTo("0");
        assertThat(transfers.status(id)).isEqualTo("FAILED");

        String rejected = "c-" + UUID.randomUUID();
        choreography.requestTransfer(rejected, from, to, new BigDecimal("1000"));
        assertThat(choreography.trace(rejected)).containsExactly("TransferRequested", "TransferRejected");
    }
}
