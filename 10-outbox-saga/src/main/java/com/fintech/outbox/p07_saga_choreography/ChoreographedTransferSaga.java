package com.fintech.outbox.p07_saga_choreography;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.outbox.p01_broker.Message;
import com.fintech.outbox.p01_broker.MessageBroker;
import com.fintech.outbox.p03_domain.AccountRepository;
import com.fintech.outbox.p03_domain.TransferService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Choreography: no coordinator. Each service reacts to events and emits the next one.
 * <pre>
 *   TransferRequested  -> [Debtor svc]      reserve  -> FundsReserved | TransferRejected
 *   FundsReserved      -> [Beneficiary svc] credit   -> BeneficiaryCredited | CreditFailed
 *   BeneficiaryCredited-> [Debtor svc]      consume  -> TransferCompleted
 *   CreditFailed       -> [Debtor svc]      release  -> TransferFailed      (compensation)
 * </pre>
 * Simple to start, but the flow is implicit: nobody "owns" it, cycles and partial failures are hard to see.
 * Mitigate with a correlation id on every event and a saga-log/monitor projection.
 */
@Component
public class ChoreographedTransferSaga {

    private final MessageBroker broker;
    private final AccountRepository accounts;
    private final TransferService transfers;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final List<String> trace = new CopyOnWriteArrayList<>();
    private volatile boolean beneficiaryDown = false;

    public ChoreographedTransferSaga(MessageBroker broker, AccountRepository accounts, TransferService transfers, TransactionTemplate tx, ObjectMapper json) {
        this.broker = broker;
        this.accounts = accounts;
        this.transfers = transfers;
        this.tx = tx;
        this.json = json;
        broker.subscribe("choreo.transfer", this::debtorService);
        broker.subscribe("choreo.transfer", this::beneficiaryService);
    }

    // --- Debtor service: owns reservations and the transfer status
    void debtorService(Message m) {
        Map<String, String> e = read(m.payload());
        switch (m.type()) {
            case "TransferRequested" -> {
                boolean ok = tx.execute(s -> accounts.reserve(e.get("from"), new BigDecimal(e.get("amount"))));
                emit(ok ? "FundsReserved" : "TransferRejected", e);
                if (!ok) tx.executeWithoutResult(s -> transfers.setStatus(e.get("transferId"), "FAILED"));
            }
            case "BeneficiaryCredited" -> {
                tx.executeWithoutResult(s -> { accounts.consumeReservation(e.get("from"), new BigDecimal(e.get("amount"))); transfers.setStatus(e.get("transferId"), "COMPLETED"); });
                emit("TransferCompleted", e);
            }
            case "CreditFailed" -> {                                            // compensation
                tx.executeWithoutResult(s -> { accounts.release(e.get("from"), new BigDecimal(e.get("amount"))); transfers.setStatus(e.get("transferId"), "FAILED"); });
                emit("TransferFailed", e);
            }
            default -> { }
        }
    }

    // --- Beneficiary service: owns credits
    void beneficiaryService(Message m) {
        if (!m.type().equals("FundsReserved")) return;
        Map<String, String> e = read(m.payload());
        if (beneficiaryDown) { emit("CreditFailed", e); return; }
        tx.executeWithoutResult(s -> accounts.credit(e.get("to"), new BigDecimal(e.get("amount"))));
        emit("BeneficiaryCredited", e);
    }

    public void requestTransfer(String transferId, String from, String to, BigDecimal amount) {
        tx.executeWithoutResult(s -> transfers.requestTransfer(transferId, from, to, amount, false));
        emit("TransferRequested", Map.of("transferId", transferId, "from", from, "to", to, "amount", amount.toPlainString()));
    }

    private void emit(String type, Map<String, String> e) {
        trace.add(e.get("transferId") + ":" + type);
        broker.publish(new Message(UUID.randomUUID().toString(), "choreo.transfer", type, e.get("transferId"), write(e)));
    }

    public List<String> trace(String transferId) { return trace.stream().filter(t -> t.startsWith(transferId + ":")).map(t -> t.substring(transferId.length() + 1)).toList(); }
    public void beneficiaryDown(boolean down) { this.beneficiaryDown = down; }

    @SuppressWarnings("unchecked")
    private Map<String, String> read(String s) { try { return json.readValue(s, Map.class); } catch (Exception e) { throw new IllegalStateException(e); } }
    private String write(Object o) { try { return json.writeValueAsString(o); } catch (Exception e) { throw new IllegalStateException(e); } }
}
