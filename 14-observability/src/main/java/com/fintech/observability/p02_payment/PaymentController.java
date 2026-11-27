package com.fintech.observability.p02_payment;

import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    public record PaymentRequest(@NotNull BigDecimal amount, @NotNull String currency) {}

    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @PostMapping
    public PaymentService.Result create(@RequestBody PaymentRequest req) {
        return payments.authorize(UUID.randomUUID().toString(), req.amount(), req.currency());
    }

    @ExceptionHandler(RestClientException.class)
    ProblemDetail downstream(RestClientException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, "fraud service unavailable");
    }
}
