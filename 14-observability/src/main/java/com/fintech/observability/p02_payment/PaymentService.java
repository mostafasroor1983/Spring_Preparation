package com.fintech.observability.p02_payment;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;

/**
 * One {@link Observation} = a timer (latency histogram) + a span (trace) + log correlation, from one API.
 * Rules for tags: LOW cardinality only on metrics (outcome, currency) - never ids or amounts, which explode the
 * time-series count. High-cardinality data (payment id) goes on the span only.
 */
@Service
public class PaymentService {

    public record Result(String paymentId, String outcome) {}

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final ObservationRegistry observations;
    private final MeterRegistry meters;
    private final RestClient fraud;
    private final WebServerApplicationContext server;
    private final DistributionSummary amounts;

    public PaymentService(ObservationRegistry observations, MeterRegistry meters, RestClient fraudClient, @Lazy WebServerApplicationContext server) {
        this.observations = observations;
        this.meters = meters;
        this.fraud = fraudClient;
        this.server = server;
        this.amounts = DistributionSummary.builder("payments.amount").baseUnit("EUR")
                .description("Distribution of payment amounts").publishPercentiles(0.5, 0.99).register(meters);
    }

    public Result authorize(String paymentId, BigDecimal amount, String currency) {
        return Observation.createNotStarted("payment.authorize", observations)
                .contextualName("authorize-payment")
                .lowCardinalityKeyValue("currency", currency)
                .highCardinalityKeyValue("payment.id", paymentId)        // span tag only
                .observe(() -> {
                    log.info("authorizing payment {} amount {} {}", paymentId, amount, currency);
                    String outcome;
                    try {
                        int score = fraud.get().uri("http://localhost:" + server.getWebServer().getPort() + "/internal/fraud/score?amount={a}", amount)
                                .retrieve().body(FraudController.Score.class).score();
                        outcome = score >= 80 ? "declined" : "approved";
                    } catch (RuntimeException e) {
                        outcome = "error";
                        count(outcome, currency);
                        log.error("fraud check failed for payment {}", paymentId);
                        throw e;                                          // observation records the error on the span
                    }
                    amounts.record(amount.doubleValue());                 // metrics are approximate by nature: double is fine HERE
                    count(outcome, currency);
                    return new Result(paymentId, outcome);
                });
    }

    private void count(String outcome, String currency) {
        Counter.builder("payments.processed").tag("outcome", outcome).tag("currency", currency)
                .description("Payments by outcome").register(meters).increment();
    }
}
