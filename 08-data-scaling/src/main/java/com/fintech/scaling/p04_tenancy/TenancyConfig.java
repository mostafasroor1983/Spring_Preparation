package com.fintech.scaling.p04_tenancy;

import org.hibernate.cfg.AvailableSettings;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Boot 3.2 does NOT wire a {@code CurrentTenantIdentifierResolver} bean into Hibernate by itself
 * (only the Hibernate {@code BeanContainer} is configured). {@code @TenantId} switches multi-tenancy on, so without
 * this customizer every session fails with "configured for multi-tenancy, but no tenant identifier specified".
 */
@Configuration
public class TenancyConfig {

    @Bean
    HibernatePropertiesCustomizer tenantResolverCustomizer(TenantIdentifierResolver resolver) {
        return props -> props.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, resolver);
    }
}
