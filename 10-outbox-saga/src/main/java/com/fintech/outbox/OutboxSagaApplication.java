package com.fintech.outbox;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class OutboxSagaApplication {
    public static void main(String[] args) {
        SpringApplication.run(OutboxSagaApplication.class, args);
    }
}
