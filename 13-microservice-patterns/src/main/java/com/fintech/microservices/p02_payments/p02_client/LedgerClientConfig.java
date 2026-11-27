package com.fintech.microservices.p02_payments.p02_client;

import feign.codec.ErrorDecoder;
import org.springframework.context.annotation.Bean;

/** Not a @Configuration on purpose: applied only to LedgerClient via @FeignClient(configuration=...). */
public class LedgerClientConfig {

    /** Translate remote HTTP errors into this service's exceptions (part of the anti-corruption boundary). */
    @Bean
    ErrorDecoder ledgerErrorDecoder() {
        ErrorDecoder fallback = new ErrorDecoder.Default();
        return (methodKey, response) -> response.status() == 404
                ? new AccountNotFoundException("ledger: " + methodKey + " -> 404")
                : fallback.decode(methodKey, response);
    }
}
