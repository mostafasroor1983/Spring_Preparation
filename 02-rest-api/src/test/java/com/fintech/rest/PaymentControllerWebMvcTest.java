package com.fintech.rest;

import com.fintech.rest.p04_web.PaymentController;
import com.fintech.rest.p02_domain.Payment;
import com.fintech.rest.p02_domain.BusinessRuleException;
import com.fintech.rest.p04_web.GlobalExceptionHandler;
import com.fintech.rest.p02_domain.PaymentNotFoundException;
import com.fintech.rest.p03_service.PaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Slice test: only the web layer is loaded, the service is mocked. Fast and focused on HTTP semantics. */
@WebMvcTest(PaymentController.class)
@Import(GlobalExceptionHandler.class)
class PaymentControllerWebMvcTest {

    @Autowired MockMvc mvc;
    @MockBean PaymentService paymentService;

    private static final String VALID = """
            {"debtorAccount":"ACC-1","creditorAccount":"ACC-2","amount":125.50,"currency":"USD","reference":"inv-42"}
            """;

    @Test
    void createReturns201WithLocation() throws Exception {
        UUID id = UUID.randomUUID();
        when(paymentService.create(any(), eq("key-12345678"))).thenReturn(new Payment(id, "ACC-1", "ACC-2",
                new BigDecimal("125.5000"), "USD", "inv-42", "ACCEPTED", Instant.parse("2024-01-01T00:00:00Z")));

        mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "key-12345678").content(VALID))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/api/v1/payments/" + id)))
                .andExpect(jsonPath("$.amount").value(125.5))
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }

    @Test
    void validationErrorsAreAggregatedAsProblemDetail() throws Exception {
        String bad = """
                {"debtorAccount":"","creditorAccount":"ACC 2","amount":-1,"currency":"XXXX","reference":"x"}
                """;
        mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "key-12345678").content(bad))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://api.fintech.example/problems/validation-error"))
                .andExpect(jsonPath("$.errors.debtorAccount").exists())
                .andExpect(jsonPath("$.errors.creditorAccount").exists())
                .andExpect(jsonPath("$.errors.amount").value("must be greater than 0"))
                .andExpect(jsonPath("$.errors.currency").value("must be a valid ISO 4217 currency code"));
    }

    @Test
    void tooManyDecimalsRejected() throws Exception {
        String bad = """
                {"debtorAccount":"ACC-1","creditorAccount":"ACC-2","amount":1.00001,"currency":"USD"}
                """;
        mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "key-12345678").content(bad))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    @Test
    void missingIdempotencyKeyIs400() throws Exception {
        mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void idempotencyKeyOutOfBoundsIs400ValidationErrorNot500() throws Exception {
        // Regression: header constraints are enforced by method validation (ConstraintViolationException), which had
        // no handler and fell through to the catch-all: a client typo became a 500 plus an ERROR log line.
        for (String key : new String[]{"abc", "k".repeat(129)}) {
            mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                            .header("Idempotency-Key", key).content(VALID))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value("https://api.fintech.example/problems/validation-error"))
                    .andExpect(jsonPath("$.errors.idempotencyKey").exists());
        }
        verifyNoInteractions(paymentService);
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "key-12345678").content("{\"amount\":\"abc\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://api.fintech.example/problems/malformed-request"));
    }

    @Test
    void notFoundIs404ProblemDetail() throws Exception {
        UUID id = UUID.randomUUID();
        when(paymentService.get(id)).thenThrow(new PaymentNotFoundException(id));
        mvc.perform(get("/api/v1/payments/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.paymentId").value(id.toString()))
                .andExpect(jsonPath("$.instance").value("/api/v1/payments/" + id));
    }

    @Test
    void businessRuleIs422() throws Exception {
        when(paymentService.create(any(), any())).thenThrow(new BusinessRuleException("SAME_ACCOUNT", "Debtor and creditor accounts must differ"));
        mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "key-12345678").content(VALID))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SAME_ACCOUNT"));
    }

    @Test
    void unexpectedExceptionHidesDetailsAndReturnsCorrelationId() throws Exception {
        when(paymentService.get(any())).thenThrow(new IllegalStateException("db password is hunter2"));
        mvc.perform(get("/api/v1/payments/{id}", UUID.randomUUID()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.correlationId").exists())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("hunter2"))));
    }
}
