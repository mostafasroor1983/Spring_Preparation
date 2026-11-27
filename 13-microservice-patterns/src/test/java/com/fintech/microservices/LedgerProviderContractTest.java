package com.fintech.microservices;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.microservices.p01_ledger.LedgerServiceApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Iterator;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Provider side: the ledger build fails if it breaks any contract its consumers published. */
@SpringBootTest(classes = LedgerServiceApplication.class, properties = "spring.config.name=application,ledger")
@AutoConfigureMockMvc
class LedgerProviderContractTest {

    @Autowired MockMvc mvc;
    final ObjectMapper om = new ObjectMapper();

    @Test
    void ledgerHonoursEveryConsumerContract() throws Exception {
        var contracts = Contracts.load("ledger");
        assertThat(contracts).hasSize(2);
        for (Contracts.Contract c : contracts) {
            MvcResult res = mvc.perform(request(org.springframework.http.HttpMethod.valueOf(c.method()), c.path())).andReturn();
            assertThat(res.getResponse().getStatus()).as(c.name() + " status").isEqualTo(c.status());
            assertThat(MediaType.parseMediaType(res.getResponse().getContentType()).isCompatibleWith(MediaType.parseMediaType(c.contentType())))
                    .as(c.name() + " content type").isTrue();
            JsonNode actual = om.readTree(res.getResponse().getContentAsString());
            for (Iterator<Map.Entry<String, JsonNode>> it = c.body().fields(); it.hasNext(); ) {
                var field = it.next();
                JsonNode got = actual.get(field.getKey());
                assertThat(got).as(c.name() + " field " + field.getKey()).isNotNull();
                JsonNode regex = c.matchers().get(field.getKey());
                if (regex != null) {
                    assertThat(got.asText()).as(c.name() + " field " + field.getKey() + " format").matches(regex.asText());
                    assertThat(got.isTextual()).as("money must be a JSON string").isEqualTo(field.getValue().isTextual());
                } else {
                    assertThat(got).as(c.name() + " field " + field.getKey()).isEqualTo(field.getValue());
                }
            }
        }
    }
}
