package com.fintech.security.p02_config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/** Demo users come from configuration (tests), never from code. Production uses an IdP or a user store. */
@ConfigurationProperties(prefix = "fintech")
public record UsersProperties(List<DemoUser> users) {
    public UsersProperties {
        if (users == null) users = List.of();
    }

    public record DemoUser(String username, String password, List<String> roles) {}
}
