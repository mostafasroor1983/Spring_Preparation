package com.fintech.observability.p02_payment;

import com.fintech.observability.p01_web.CorrelationIdFilter;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Pretend downstream service (same app for convenience). Records the propagation headers it received. */
@RestController
@RequestMapping("/internal/fraud")
public class FraudController {

    public record Score(int score) {}

    public final Map<String, String> lastHeaders = new ConcurrentHashMap<>();

    @GetMapping("/score")
    public Score score(@RequestParam BigDecimal amount,
                       @RequestHeader(value = "traceparent", required = false) String traceparent,
                       @RequestHeader(value = CorrelationIdFilter.HEADER, required = false) String corr) {
        if (traceparent != null) lastHeaders.put("traceparent", traceparent);
        if (corr != null) lastHeaders.put("correlation", corr);
        if (amount.compareTo(new BigDecimal("666")) == 0) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "fraud model crashed"); // failure injection
        }
        return new Score(amount.compareTo(new BigDecimal("1000")) > 0 ? 90 : 10);
    }
}
