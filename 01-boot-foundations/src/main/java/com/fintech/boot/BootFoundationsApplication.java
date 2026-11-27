package com.fintech.boot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point. {@link SpringBootApplication} = {@code @Configuration} + {@code @EnableAutoConfiguration}
 * + {@code @ComponentScan} of this package and below.
 *
 * <p>Note that the auto-configuration in {@code com.fintech.boot.p03_autoconfig} is deliberately NOT picked up by
 * component scanning: it is registered through
 * {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}, exactly like a
 * third-party starter would be. That is the whole point of the module: user config beats auto-config because
 * auto-config classes are processed after user {@code @Configuration} classes.</p>
 */
@SpringBootApplication(scanBasePackages = {"com.fintech.boot.p01_config", "com.fintech.boot.p02_service"})
@ConfigurationPropertiesScan("com.fintech.boot.p01_config")
public class BootFoundationsApplication {
    public static void main(String[] args) {
        SpringApplication.run(BootFoundationsApplication.class, args);
    }
}
