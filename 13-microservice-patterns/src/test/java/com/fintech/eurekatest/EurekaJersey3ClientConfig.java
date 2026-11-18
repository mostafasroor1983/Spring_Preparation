package com.fintech.eurekatest;

import com.netflix.discovery.Jersey3DiscoveryClientOptionalArgs;
import com.netflix.discovery.shared.transport.jersey.TransportClientFactories;
import com.netflix.discovery.shared.transport.jersey3.Jersey3TransportClientFactories;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Only needed because the Eureka SERVER shares the classpath with the clients in this test.
 * Spring Cloud Netflix 4.1 registers its RestTemplate transport only when {@code org.glassfish.jersey.client.JerseyClient}
 * is absent; eureka-server brings Jersey 3 in, so no transport bean exists at all. In a real deployment the client
 * service does not depend on eureka-server and the RestTemplate transport is used automatically.
 */
@Configuration
public class EurekaJersey3ClientConfig {

    @Bean
    TransportClientFactories<?> jersey3TransportClientFactories() {
        return Jersey3TransportClientFactories.getInstance();
    }

    @Bean
    Jersey3DiscoveryClientOptionalArgs jersey3DiscoveryClientOptionalArgs() {
        return new Jersey3DiscoveryClientOptionalArgs();
    }
}
