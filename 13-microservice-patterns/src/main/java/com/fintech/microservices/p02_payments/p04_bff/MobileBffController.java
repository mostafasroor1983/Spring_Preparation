package com.fintech.microservices.p02_payments.p04_bff;

import com.fintech.microservices.p02_payments.p02_client.AccountNotFoundException;
import com.fintech.microservices.p02_payments.p02_client.LedgerClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Backend-for-Frontend: one round-trip for the mobile app instead of N chatty calls over a 4G link.
 * Fans out in parallel, shapes the payload for the screen (pre-formatted balance, last 3 items), and degrades
 * gracefully: if the non-critical transactions call fails or times out, the screen still renders the balance.
 */
@RestController
@RequestMapping("/bff/mobile")
public class MobileBffController {

    public record TxItem(String label, String amount) {}
    public record MobileAccountSummary(String accountId, String displayBalance, List<TxItem> recent, boolean degraded, List<String> warnings) {}

    private final LedgerClient ledger;
    private final ExecutorService fanOut = Executors.newFixedThreadPool(8);

    public MobileBffController(LedgerClient ledger) {
        this.ledger = ledger;
    }

    @GetMapping("/accounts/{id}")
    public MobileAccountSummary summary(@PathVariable String id) {
        CompletableFuture<LedgerClient.AccountDto> account = CompletableFuture.supplyAsync(() -> ledger.account(id), fanOut);
        CompletableFuture<List<LedgerClient.TransactionDto>> txs = CompletableFuture.supplyAsync(() -> ledger.transactions(id), fanOut);

        LedgerClient.AccountDto a;
        try {
            a = account.join();                                   // critical: failure fails the request
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException re) throw re;
            throw e;
        }
        List<String> warnings = new ArrayList<>();
        List<TxItem> recent = List.of();
        try {
            recent = txs.join().stream()
                    .sorted(Comparator.comparing(LedgerClient.TransactionDto::bookedAt).reversed())
                    .limit(3)
                    .map(t -> new TxItem(t.description(), format(a.currency(), t.amount())))
                    .toList();
        } catch (CompletionException e) {
            warnings.add("recent transactions unavailable");      // optional: degrade instead of failing
        }
        return new MobileAccountSummary(a.accountId(), format(a.currency(), a.balance()), recent, !warnings.isEmpty(), warnings);
    }

    @ExceptionHandler(AccountNotFoundException.class)
    ProblemDetail notFound(AccountNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "account not found");
    }

    static String format(String currency, BigDecimal amount) {
        return currency + " " + amount.setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString();
    }
}
