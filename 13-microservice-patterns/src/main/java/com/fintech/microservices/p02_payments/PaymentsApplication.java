package com.fintech.microservices.p02_payments;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication
@EnableFeignClients
@ConfigurationPropertiesScan
public class PaymentsApplication {
    public static void main(String[] args) {
        new SpringApplicationBuilder(PaymentsApplication.class).properties("spring.config.name=application,payments").run(args);
    }
}
