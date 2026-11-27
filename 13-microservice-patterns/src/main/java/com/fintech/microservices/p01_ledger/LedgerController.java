package com.fintech.microservices.p01_ledger;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accounts")
public class LedgerController {

    /** Money on the wire as a string: no binary floating point anywhere between services. */
    public record AccountView(String accountId, String currency, @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal balance) {}
    public record TransactionView(String id, @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount, String description, Instant bookedAt) {}

    static class AccountNotFound extends RuntimeException {
        AccountNotFound(String id) { super(id); }
    }

    private static final Map<String, AccountView> ACCOUNTS = Map.of(
            "ACC-1", new AccountView("ACC-1", "EUR", new BigDecimal("125.50")),
            "ACC-TXFAIL", new AccountView("ACC-TXFAIL", "EUR", new BigDecimal("10.00")),
            "ACC-SLOW", new AccountView("ACC-SLOW", "GBP", new BigDecimal("99.99")));

    @GetMapping("/{id}")
    public AccountView account(@PathVariable String id) {
        AccountView a = ACCOUNTS.get(id);
        if (a == null) throw new AccountNotFound(id);
        return a;
    }

    @GetMapping("/{id}/transactions")
    public List<TransactionView> transactions(@PathVariable String id) throws InterruptedException {
        if (!ACCOUNTS.containsKey(id)) throw new AccountNotFound(id);
        if (id.equals("ACC-TXFAIL")) throw new IllegalStateException("transactions store down");   // failure injection
        if (id.equals("ACC-SLOW")) Thread.sleep(2_000);                                              // latency injection
        Instant t = Instant.parse("2025-01-10T10:00:00Z");
        return List.of(
                new TransactionView("tx-1", new BigDecimal("-20.00"), "Coffee", t),
                new TransactionView("tx-2", new BigDecimal("100.00"), "Salary", t.plusSeconds(3600)),
                new TransactionView("tx-3", new BigDecimal("-4.50"), "Bus", t.plusSeconds(7200)),
                new TransactionView("tx-4", new BigDecimal("50.00"), "Refund", t.plusSeconds(10800)));
    }

    @ExceptionHandler(AccountNotFound.class)
    ProblemDetail notFound(AccountNotFound e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Account " + e.getMessage() + " not found");
        pd.setType(URI.create("https://api.fintech.example/problems/account-not-found"));
        return pd;
    }

    @ExceptionHandler(IllegalStateException.class)
    ProblemDetail broken(IllegalStateException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "internal error");
    }
}
