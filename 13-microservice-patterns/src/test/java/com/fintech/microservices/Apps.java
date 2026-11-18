package com.fintech.microservices;

import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.LinkedHashMap;
import java.util.Map;

/** Start several Spring Boot apps in one JVM, each on a random port with its own config file. */
public final class Apps {
    private Apps() {}

    public static ConfigurableApplicationContext start(Class<?> app, String configName, Map<String, String> props) {
        return start(app, configName, props, new Class<?>[0]);
    }

    public static ConfigurableApplicationContext start(Class<?> app, String configName, Map<String, String> props, Class<?>... extraSources) {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("spring.config.name", configName == null ? "application" : "application," + configName);
        all.put("server.port", "0");
        all.putAll(props);                                     // overrides win; no duplicate command-line keys
        String[] args = all.entrySet().stream().map(e -> "--" + e.getKey() + "=" + e.getValue()).toArray(String[]::new);
        return new SpringApplicationBuilder(app).sources(extraSources).run(args);
    }

    public static int port(ConfigurableApplicationContext ctx) {
        return Integer.parseInt(ctx.getEnvironment().getProperty("local.server.port"));
    }
}
