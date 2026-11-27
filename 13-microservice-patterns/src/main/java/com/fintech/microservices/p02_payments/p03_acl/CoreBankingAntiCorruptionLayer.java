package com.fintech.microservices.p02_payments.p03_acl;

import com.fintech.microservices.p02_payments.p01_domain.Account;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Currency;
import java.util.Optional;

/**
 * Anti-corruption layer (DDD): translates the legacy model into ours at the boundary, validating as it goes.
 * Bad legacy data is rejected here with a clear error instead of propagating nonsense into the domain.
 */
@Component
public class CoreBankingAntiCorruptionLayer {

    public static class LegacyDataException extends RuntimeException {
        public LegacyDataException(String msg) { super(msg); }
    }

    private final LegacyCoreBanking legacy;

    public CoreBankingAntiCorruptionLayer(LegacyCoreBanking legacy) { this.legacy = legacy; }

    public Optional<Account> findAccount(String accountId) {
        return legacy.fetch(toLegacyId(accountId)).map(this::translate);
    }

    Account translate(LegacyAccountRecord r) {
        Currency ccy = currencyFromNumeric(r.CCY_CD());
        BigDecimal balance = BigDecimal.valueOf(r.BAL_MINOR(), ccy.getDefaultFractionDigits());
        Account.Status status = switch (r.STAT()) {
            case "A" -> Account.Status.ACTIVE;
            case "F" -> Account.Status.FROZEN;
            case "C" -> Account.Status.CLOSED;
            default -> throw new LegacyDataException("unknown legacy status " + r.STAT());
        };
        LocalDate opened = LocalDate.parse(r.OPEN_DT(), DateTimeFormatter.BASIC_ISO_DATE);
        return new Account("ACC-" + Integer.parseInt(r.ACCT_NO()), ccy, balance, status, opened, "legacy-core");
    }

    /** "ACC-123" (ours) -> "0000123" (theirs, zero-padded to 7). */
    static String toLegacyId(String accountId) {
        String digits = accountId.replaceFirst("^ACC-", "");
        if (!digits.matches("\\d{1,7}")) throw new IllegalArgumentException("not a legacy-mappable id: " + accountId);
        return String.format("%07d", Integer.parseInt(digits));
    }

    static Currency currencyFromNumeric(String numeric) {
        int code = Integer.parseInt(numeric);
        return Currency.getAvailableCurrencies().stream()
                .filter(c -> c.getNumericCode() == code)
                .findFirst()
                .orElseThrow(() -> new LegacyDataException("unknown ISO-4217 numeric code " + numeric));
    }
}
