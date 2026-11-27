package com.fintech.testing.p05_web;

import com.fintech.testing.p01_domain.Payment;
import com.fintech.testing.p04_service.PaymentService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Layer 2: web slice. Only MVC infrastructure + this controller; the service is a mock. */
@WebMvcTest(PaymentController.class)
class PaymentControllerSliceTest {

    @Autowired MockMvc mvc;
    @MockBean PaymentService service;

    @Test
    void mapsRequestToCommandAndReturns201() throws Exception {
        when(service.pay(any())).thenReturn(new PaymentService.Receipt("p-1", Payment.Status.ACCEPTED, new BigDecimal("0.50"), LocalDate.of(2025, 3, 12)));
        mvc.perform(post("/api/payments").header("Idempotency-Key", "k-1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"debtor\":\"alice\",\"amount\":10.00,\"currency\":\"GBP\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.settlementDate").value("2025-03-12"));
        verify(service).pay(new PaymentService.Command("k-1", "alice", new BigDecimal("10.00"), "GBP"));
    }

    @Test
    void validationHappensBeforeTheServiceIsTouched() throws Exception {
        mvc.perform(post("/api/payments").header("Idempotency-Key", "k-2").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"debtor\":\"\",\"amount\":10.001,\"currency\":\"gbp\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/payments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"debtor\":\"a\",\"amount\":1,\"currency\":\"GBP\"}"))
                .andExpect(status().isBadRequest());                                  // missing Idempotency-Key
        verifyNoInteractions(service);
    }
}
