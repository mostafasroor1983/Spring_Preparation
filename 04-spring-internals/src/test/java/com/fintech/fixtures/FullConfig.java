package com.fintech.fixtures; // outside the @SpringBootApplication scan root on purpose

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** proxyBeanMethods=true (default): calling a() from b() goes through the CGLIB subclass and returns the singleton. */
@Configuration
public class FullConfig {
    public record A() {}
    public record B(A a) {}

    @Bean A a() { return new A(); }
    @Bean B b() { return new B(a()); }
}
