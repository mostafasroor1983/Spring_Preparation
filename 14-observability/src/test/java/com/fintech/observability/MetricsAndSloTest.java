package com.fintech.observability;

import com.fintech.observability.p03_slo.LiveSloService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureObservability
@Import(TestTracingConfig.class)
class MetricsAndSloTest {

    @LocalServerPort int port;
    @Autowired MeterRegistry registry;
    @Autowired LiveSloService slo;

    private int pay(String amount) {
        try {
            return RestClient.create("http://localhost:" + port).post().uri("/api/payments").contentType(MediaType.APPLICATION_JSON)
                    .body("{\"amount\":" + amount + ",\"currency\":\"GBP\"}").retrieve().toBodilessEntity().getStatusCode().value();
        } catch (org.springframework.web.client.HttpStatusCodeException e) {
            return e.getStatusCode().value();
        }
    }

    /** The Spring context (and its MeterRegistry) is cached across test classes, so assert on deltas. */
    private double counter(String outcome) {
        var c = registry.find("payments.processed").tags("outcome", outcome, "currency", "GBP").counter();
        return c == null ? 0 : c.count();
    }

    private long timer(String error) {
        var t = registry.find("payment.authorize").tags("currency", "GBP", "error", error).timer();
        return t == null ? 0 : t.count();
    }

    @Test
    void businessMetricsTimersAndSloSlisAreRecorded() {
        double approved0 = counter("approved"), declined0 = counter("declined"), error0 = counter("error");
        long ok0 = timer("none"), failed0 = timer("InternalServerError");
        long amounts0 = registry.get("payments.amount").summary().count();
        LiveSloService.Sli avail0 = slo.availability("/api/payments");
        LiveSloService.Sli lat0 = slo.latency("/api/payments", Duration.ofSeconds(1));

        for (int i = 0; i < 18; i++) pay("50.00");        // approved
        pay("5000.00");                                    // declined (score 90)
        pay("666");                                        // failure injection -> 502

        assertThat(counter("approved") - approved0).isEqualTo(18);
        assertThat(counter("declined") - declined0).isEqualTo(1);
        assertThat(counter("error") - error0).isEqualTo(1);

        assertThat(timer("none") - ok0).isEqualTo(19);
        assertThat(timer("InternalServerError") - failed0).isEqualTo(1);       // error tag = exception simple name
        assertThat(registry.get("payments.amount").summary().count() - amounts0).isEqualTo(19);
        assertThat(registry.get("http.client.requests").tag("uri", "/internal/fraud/score?amount={a}").timers()).isNotEmpty(); // URI template, not raw URL: bounded cardinality

        LiveSloService.Sli avail = slo.availability("/api/payments");
        long total = avail.total() - avail0.total(), good = avail.good() - avail0.good();
        assertThat(total).isEqualTo(20);
        assertThat(good).isEqualTo(19);
        assertThat((double) good / total).isEqualTo(0.95);                     // 95 %: far below a 99.9 % SLO
        LiveSloService.Sli lat = slo.latency("/api/payments", Duration.ofSeconds(1));
        assertThat(lat.total() - lat0.total()).isEqualTo(20);
        assertThat(lat.good() - lat0.good()).isBetween(18L, 20L);              // all local calls are well under 1 s
    }

    @Test
    void prometheusScrapeExposesSloBucketsAndCommonTags() {
        pay("10.00");
        String scrape = RestClient.create("http://localhost:" + port).get().uri("/actuator/prometheus").retrieve().body(String.class);
        assertThat(scrape).contains("http_server_requests_seconds_bucket{application=\"payments-observability\"")
                .contains("le=\"0.3\"")
                .contains("payments_processed_total")
                .contains("payment_authorize_seconds_bucket");                  // percentiles histogram enabled
    }
}
