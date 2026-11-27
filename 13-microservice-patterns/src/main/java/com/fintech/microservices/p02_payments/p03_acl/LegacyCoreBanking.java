package com.fintech.microservices.p02_payments.p03_acl;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

/** Stand-in for the legacy system's client (MQ/SOAP/fixed-width over TCP in real life). */
@Component
public class LegacyCoreBanking {

    private final Map<String, LegacyAccountRecord> records = Map.of(
            "0000123", new LegacyAccountRecord("0000123", "978", 12_550, "A", "20190301"),
            "0000777", new LegacyAccountRecord("0000777", "392", 150_000, "F", "20200115"),   // JPY: 0 decimals
            "0000999", new LegacyAccountRecord("0000999", "001", 100, "A", "20200115"));      // unassigned ISO numeric code (999 is valid: XXX)

    public Optional<LegacyAccountRecord> fetch(String acctNo) {
        return Optional.ofNullable(records.get(acctNo));
    }
}
