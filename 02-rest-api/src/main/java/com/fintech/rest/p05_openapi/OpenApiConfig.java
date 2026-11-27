package com.fintech.rest.p05_openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI().info(new Info()
                .title("Fintech Payments API")
                .version("v1")
                .description("Reference REST API: Bean Validation, RFC 7807 errors, idempotent POST.")
                .contact(new Contact().name("Payments platform team")));
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
