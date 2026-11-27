package com.fintech.microservices.p01_ledger;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** The downstream "ledger-service". Scans only its own package. */
@SpringBootApplication
public class LedgerServiceApplication {
    public static void main(String[] args) {
        new SpringApplicationBuilder(LedgerServiceApplication.class).properties("spring.config.name=application,ledger").run(args);
    }
}
