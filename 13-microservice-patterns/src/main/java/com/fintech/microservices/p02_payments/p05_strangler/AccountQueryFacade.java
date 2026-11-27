package com.fintech.microservices.p02_payments.p05_strangler;

import com.fintech.microservices.p02_payments.p03_acl.CoreBankingAntiCorruptionLayer;
import com.fintech.microservices.p02_payments.p02_client.LedgerClient;
import com.fintech.microservices.p02_payments.p01_domain.Account;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Currency;

/** The facade callers use. Both paths return the same domain model, so callers cannot tell which system answered. */
@Service
public class AccountQueryFacade {

    private final StranglerRouter router;
    private final LedgerClient modern;
    private final CoreBankingAntiCorruptionLayer legacy;

    public AccountQueryFacade(StranglerRouter router, LedgerClient modern, CoreBankingAntiCorruptionLayer legacy) {
        this.router = router;
        this.modern = modern;
        this.legacy = legacy;
    }

    public Account account(String operation, String customerId, String accountId, String legacyAccountId) {
        if (router.route(operation, customerId) == StranglerRouter.Target.MODERN) {
            LedgerClient.AccountDto dto = modern.account(accountId);
            return new Account(dto.accountId(), Currency.getInstance(dto.currency()), dto.balance(), Account.Status.ACTIVE, LocalDate.of(2019, 3, 1), "ledger-service");
        }
        return legacy.findAccount(legacyAccountId).orElseThrow();
    }
}
