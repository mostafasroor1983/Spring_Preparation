package com.fintech.rest.p04_web;

import com.fintech.rest.p01_validation.ValidCurrency;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;

/**
 * Inbound DTO. Never expose entities over HTTP: the wire contract and the persistence model evolve independently.
 * Money is {@link BigDecimal}, bounded in scale and magnitude so the DB column (NUMERIC(19,4)) cannot overflow.
 */
@Schema(description = "Request to create a payment")
public record CreatePaymentRequest(
        @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9-]+$")
        @Schema(example = "ACC-123") String debtorAccount,

        @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9-]+$")
        @Schema(example = "ACC-456") String creditorAccount,

        @NotNull @Positive @Digits(integer = 15, fraction = 4)
        @Schema(example = "125.50") BigDecimal amount,

        @NotNull @ValidCurrency
        @Schema(example = "USD") String currency,

        @Size(max = 140)
        @Schema(example = "Invoice 42") String reference) {
    /** Wire -> domain command, after Bean Validation has run on this DTO. */
    public com.fintech.rest.p02_domain.NewPayment toCommand() {
        return new com.fintech.rest.p02_domain.NewPayment(debtorAccount, creditorAccount, amount, currency, reference);
    }
}
