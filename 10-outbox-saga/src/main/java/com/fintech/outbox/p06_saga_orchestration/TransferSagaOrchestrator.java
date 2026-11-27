package com.fintech.outbox.p06_saga_orchestration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.outbox.p03_domain.AccountRepository;
import com.fintech.outbox.p03_domain.TransferService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Orchestration: one coordinator calls each participant in turn and persists progress after every step.
 * <pre>
 *   1. reserve funds on the debtor      (compensation: release reservation)
 *   2. credit the beneficiary           (compensation: debit the beneficiary back)
 *   3. consume reservation + mark transfer COMPLETED
 * </pre>
 * Each step is its own local transaction. On failure at step k, compensations k-1..1 run in reverse order.
 * {@code crashBeforeStep} simulates the orchestrator dying; {@link #resume} continues from persisted state,
 * which is why steps and compensations must be idempotent.
 */
@Service
public class TransferSagaOrchestrator {

    public record TransferCommand(String transferId, String from, String to, BigDecimal amount) {}
    public enum Outcome { COMPLETED, COMPENSATED }

    private final AccountRepository accounts;
    private final TransferService transfers;
    private final SagaRepository sagas;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final AtomicInteger crashBeforeStep = new AtomicInteger(-1);
    private volatile boolean failCreditStep = false;

    public TransferSagaOrchestrator(AccountRepository accounts, TransferService transfers, SagaRepository sagas, TransactionTemplate tx, ObjectMapper json) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.sagas = sagas;
        this.tx = tx;
        this.json = json;
    }

    public Outcome start(TransferCommand cmd) {
        tx.executeWithoutResult(s -> {
            transfers.requestTransfer(cmd.transferId(), cmd.from(), cmd.to(), cmd.amount(), false);
            sagas.create(cmd.transferId(), "Transfer", write(cmd));
        });
        return resume(cmd.transferId());
    }

    /** Idempotent: can be called after a crash, or twice by two orchestrator instances (second finds COMPLETED). */
    public Outcome resume(String sagaId) {
        SagaRepository.SagaRow row = sagas.find(sagaId).orElseThrow();
        TransferCommand cmd = read(row.payload());
        if (row.state().equals("COMPLETED")) return Outcome.COMPLETED;
        if (row.state().equals("FAILED")) return Outcome.COMPENSATED;
        int step = row.currentStep();
        if (row.state().equals("COMPENSATING")) { compensate(cmd, step); return Outcome.COMPENSATED; }

        List<Step> steps = steps(cmd);
        for (int i = step; i < steps.size(); i++) {
            if (crashBeforeStep.compareAndSet(i, -1)) throw new IllegalStateException("orchestrator crashed before step " + i);
            try {
                steps.get(i).action().run();
                sagas.update(sagaId, "RUNNING", i + 1);
            } catch (RuntimeException failure) {
                sagas.update(sagaId, "COMPENSATING", i);            // persisted BEFORE compensating: survives a crash here too
                compensate(cmd, i);
                return Outcome.COMPENSATED;
            }
        }
        sagas.update(sagaId, "COMPLETED", steps.size());
        return Outcome.COMPLETED;
    }

    private void compensate(TransferCommand cmd, int failedStep) {
        List<Step> steps = steps(cmd);
        for (int i = failedStep - 1; i >= 0; i--) {
            steps.get(i).compensation().run();
            sagas.update(cmd.transferId(), "COMPENSATING", i);
        }
        tx.executeWithoutResult(s -> transfers.setStatus(cmd.transferId(), "FAILED"));
        sagas.update(cmd.transferId(), "FAILED", 0);
    }

    private record Step(String name, Runnable action, Runnable compensation) {}

    private List<Step> steps(TransferCommand c) {
        return List.of(
                new Step("reserve", () -> tx.executeWithoutResult(s -> {
                    if (!accounts.reserve(c.from(), c.amount())) throw new IllegalStateException("insufficient funds");
                }), () -> tx.executeWithoutResult(s -> accounts.release(c.from(), c.amount()))),
                new Step("credit", () -> tx.executeWithoutResult(s -> {
                    if (failCreditStep) throw new IllegalStateException("beneficiary service unavailable");
                    if (!accounts.credit(c.to(), c.amount())) throw new IllegalStateException("unknown beneficiary");
                }), () -> tx.executeWithoutResult(s -> accounts.credit(c.to(), c.amount().negate()))),
                new Step("complete", () -> tx.executeWithoutResult(s -> {
                    accounts.consumeReservation(c.from(), c.amount());
                    transfers.setStatus(c.transferId(), "COMPLETED");
                }), () -> { /* nothing after the last step */ })
        );
    }

    public void crashBeforeStep(int step) { crashBeforeStep.set(step); }
    public void failCreditStep(boolean fail) { this.failCreditStep = fail; }

    private String write(Object o) { try { return json.writeValueAsString(o); } catch (Exception e) { throw new IllegalStateException(e); } }
    private TransferCommand read(String s) { try { return json.readValue(s, TransferCommand.class); } catch (Exception e) { throw new IllegalStateException(e); } }
}
