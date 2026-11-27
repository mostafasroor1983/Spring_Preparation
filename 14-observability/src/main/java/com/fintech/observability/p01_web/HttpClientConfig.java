package com.fintech.observability.p01_web;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfig {

    /**
     * Build from the auto-configured {@link RestClient.Builder}: it carries the ObservationRegistry, so every call
     * gets a client span, http.client.requests metrics and a W3C {@code traceparent} header automatically.
     * A client created with {@code RestClient.create()} gets none of that.
     * The interceptor forwards the correlation id as well (it is not part of the W3C context).
     */
    @Bean
    RestClient fraudClient(RestClient.Builder builder) {
        return builder
                .requestInterceptor((request, body, execution) -> {
                    String corr = MDC.get(CorrelationIdFilter.MDC_KEY);
                    if (corr != null) request.getHeaders().set(CorrelationIdFilter.HEADER, corr);
                    return execution.execute(request, body);
                })
                .build();
    }
}
