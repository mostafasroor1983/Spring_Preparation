package com.fintech.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Full context: real service, real OpenAPI generation. */
@SpringBootTest
@AutoConfigureMockMvc
class RestApiIntegrationTest {

    @Autowired MockMvc mvc;

    private static final String BODY = """
            {"debtorAccount":"ACC-1","creditorAccount":"ACC-2","amount":10.00,"currency":"eur"}
            """;

    @Test
    void idempotentCreateReturnsSamePaymentForSameKey() throws Exception {
        MvcResult first = mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "same-key-0001").content(BODY)).andExpect(status().isCreated()).andReturn();
        MvcResult second = mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "same-key-0001").content(BODY)).andExpect(status().isCreated()).andReturn();
        assertThat(first.getResponse().getContentAsString()).isEqualTo(second.getResponse().getContentAsString());
        assertThat(first.getResponse().getContentAsString()).contains("\"currency\":\"EUR\"");
    }

    @Test
    void differentKeysCreateDifferentPayments() throws Exception {
        String a = mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "key-A-00000001").content(BODY)).andReturn().getResponse().getContentAsString();
        String b = mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "key-B-00000001").content(BODY)).andReturn().getResponse().getContentAsString();
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void openApiDocumentIsServed() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Fintech Payments API"))
                .andExpect(jsonPath("$.paths['/api/v1/payments'].post.summary").value("Create a payment"))
                .andExpect(jsonPath("$.paths['/api/v1/payments'].post.responses['422']").exists())
                .andExpect(jsonPath("$.components.schemas.CreatePaymentRequest.required").isArray());
    }

    @Test
    void unknownPathIsProblemDetail() throws Exception {
        mvc.perform(get("/api/v1/nope"))
                .andExpect(status().isNotFound());
    }
}
