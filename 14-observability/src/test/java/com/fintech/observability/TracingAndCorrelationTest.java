package com.fintech.observability;

import com.fintech.observability.p02_payment.FraudController;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/** @AutoConfigureObservability: Spring Boot tests disable tracing/metrics export by default. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureObservability
@Import(TestTracingConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class TracingAndCorrelationTest {

    @LocalServerPort int port;
    @Autowired InMemorySpanExporter spans;
    @Autowired FraudController fraud;
    RestClient http;

    @BeforeEach
    void setup() {
        spans.reset();
        fraud.lastHeaders.clear();
        http = RestClient.create("http://localhost:" + port);
    }

    private ResponseEntity<String> pay(String amount, String correlationId) {
        var req = http.post().uri("/api/payments").contentType(MediaType.APPLICATION_JSON)
                .body("{\"amount\":" + amount + ",\"currency\":\"EUR\"}");
        if (correlationId != null) req = req.header("X-Correlation-Id", correlationId);
        return req.retrieve().toEntity(String.class);
    }

    @Test
    void oneTraceSpansServerCustomClientAndDownstreamServerSpans(CapturedOutput logs) {
        ResponseEntity<String> res = pay("120.00", "corr-abc-1");
        assertThat(res.getHeaders().getFirst("X-Correlation-Id")).isEqualTo("corr-abc-1");
        assertThat(res.getBody()).contains("approved");

        await().atMost(Duration.ofSeconds(5)).until(() -> spans.getFinishedSpanItems().size() >= 4);
        List<SpanData> finished = spans.getFinishedSpanItems();
        Set<String> traceIds = finished.stream().map(SpanData::getTraceId).collect(Collectors.toSet());
        assertThat(traceIds).hasSize(1);                                       // one distributed trace

        SpanData custom = finished.stream().filter(s -> s.getName().equals("authorize-payment")).findFirst().orElseThrow();
        assertThat(custom.getAttributes().asMap().toString()).contains("payment.id").contains("currency=EUR");
        assertThat(finished).anyMatch(s -> s.getKind() == io.opentelemetry.api.trace.SpanKind.CLIENT);
        assertThat(finished.stream().filter(s -> s.getKind() == io.opentelemetry.api.trace.SpanKind.SERVER)).hasSize(2);
        SpanData root = finished.stream().filter(s -> !s.getParentSpanContext().isValid()).findFirst().orElseThrow();
        assertThat(root.getAttributes().asMap().toString()).contains("correlation.id=corr-abc-1");

        // W3C propagation: the downstream received traceparent = 00-<traceId>-<parentSpanId>-01
        String traceparent = fraud.lastHeaders.get("traceparent");
        assertThat(traceparent).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01").contains(traceIds.iterator().next());
        assertThat(fraud.lastHeaders.get("correlation")).isEqualTo("corr-abc-1");  // correlation id forwarded too

        // Logs carry both ids: search logs by correlation id, jump to the trace by trace id.
        assertThat(logs.getOut()).containsPattern("corr=corr-abc-1\\].*authorizing payment");
        assertThat(logs.getOut()).contains(traceIds.iterator().next());
    }

    @Test
    void missingOrMaliciousCorrelationIdIsReplaced() {
        String generated = pay("1.00", null).getHeaders().getFirst("X-Correlation-Id");
        assertThat(generated).matches("[0-9a-f-]{36}");
        // CR/LF is already refused by the HTTP client; anything outside [A-Za-z0-9._-]{1,64} is replaced server-side too
        String sanitized = pay("1.00", "x\" OR 1=1; <script>").getHeaders().getFirst("X-Correlation-Id");
        assertThat(sanitized).matches("[0-9a-f-]{36}");                       // injection attempt rejected
        String tooLong = pay("1.00", "a".repeat(200)).getHeaders().getFirst("X-Correlation-Id");
        assertThat(tooLong).matches("[0-9a-f-]{36}");
    }

    @Test
    void failureInjection_downstreamErrorMarksSpansAsErrors() {
        assertThatThrownBy(() -> pay("666", "corr-err")).isInstanceOf(HttpServerErrorException.BadGateway.class);
        await().atMost(Duration.ofSeconds(5)).until(() -> spans.getFinishedSpanItems().stream().anyMatch(s -> s.getName().equals("authorize-payment")));
        SpanData custom = spans.getFinishedSpanItems().stream().filter(s -> s.getName().equals("authorize-payment")).findFirst().orElseThrow();
        assertThat(custom.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
        assertThat(custom.getEvents()).anyMatch(e -> e.getName().equals("exception"));
    }
}
