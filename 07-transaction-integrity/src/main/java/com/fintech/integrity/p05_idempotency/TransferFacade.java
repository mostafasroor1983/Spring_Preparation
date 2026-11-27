package com.fintech.integrity.p05_idempotency;

import com.fintech.integrity.p03_ledger.JournalEntry;
import com.fintech.integrity.p03_ledger.LedgerService;
import com.fintech.integrity.p03_ledger.PostingCommand;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/** The API-facing operation: idempotent wallet-to-wallet transfer. */
@Service
public class TransferFacade {

    public record TransferRequest(String fromWallet, String toWallet, BigDecimal amount) {}
    public record TransferResult(long journalId, String fromWallet, String toWallet, BigDecimal amount) {}

    private final IdempotencyService idempotency;
    private final LedgerService ledger;

    public TransferFacade(IdempotencyService idempotency, LedgerService ledger) {
        this.idempotency = idempotency;
        this.ledger = ledger;
    }

    public TransferResult transfer(String idempotencyKey, TransferRequest req, String actor) {
        return idempotency.execute(idempotencyKey, req, TransferResult.class, () -> {
            JournalEntry j = ledger.post(idempotencyKey, "transfer " + req.fromWallet() + "->" + req.toWallet(),
                    List.of(PostingCommand.debit(req.fromWallet(), req.amount()), PostingCommand.credit(req.toWallet(), req.amount())), actor);
            return new TransferResult(j.getId(), req.fromWallet(), req.toWallet(), req.amount());
        });
    }
}
