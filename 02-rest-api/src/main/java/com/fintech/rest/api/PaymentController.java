package com.fintech.rest.api;

import com.fintech.rest.api.dto.CreatePaymentRequest;
import com.fintech.rest.api.dto.PaymentResponse;
import com.fintech.rest.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

@RestController
@RequestMapping(path = "/api/v1/payments", produces = "application/json")
@Validated
@Tag(name = "Payments", description = "Create and read payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping(consumes = "application/json")
    @Operation(summary = "Create a payment", description = "Idempotent on the Idempotency-Key header.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Created"),
            @ApiResponse(responseCode = "400", description = "Validation error (RFC 7807)"),
            @ApiResponse(responseCode = "422", description = "Business rule violated (RFC 7807)")
    })
    public ResponseEntity<PaymentResponse> create(
            @Parameter(description = "Client-generated unique key, replayed requests return the same payment")
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128) String idempotencyKey,
            @Valid @RequestBody CreatePaymentRequest request) {
        PaymentResponse created = paymentService.create(request, idempotencyKey);
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Fetch a payment by id")
    public PaymentResponse get(@PathVariable UUID id) {
        return paymentService.get(id);
    }
}
