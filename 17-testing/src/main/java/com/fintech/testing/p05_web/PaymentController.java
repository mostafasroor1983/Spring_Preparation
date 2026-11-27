package com.fintech.testing.p05_web;

import com.fintech.testing.p04_service.PaymentService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    public record PayRequest(@NotBlank String debtor, @NotNull @Positive @Digits(integer = 15, fraction = 2) BigDecimal amount,
                             @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency) {}

    private final PaymentService service;

    public PaymentController(PaymentService service) { this.service = service; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentService.Receipt pay(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody PayRequest req) {
        return service.pay(new PaymentService.Command(key, req.debtor(), req.amount(), req.currency()));
    }
}
