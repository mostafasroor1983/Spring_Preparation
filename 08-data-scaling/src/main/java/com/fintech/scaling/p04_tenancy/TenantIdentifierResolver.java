package com.fintech.scaling.p04_tenancy;

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.stereotype.Component;

/**
 * Hibernate asks this on every session. With {@code @TenantId} on an entity (discriminator strategy), Hibernate
 * adds {@code where tenant = ?} to every query and sets the column on insert, and refuses to load a row whose
 * tenant differs. Registered with Hibernate in {@link TenancyConfig} (Boot does not do it automatically).
 */
@Component
public class TenantIdentifierResolver implements CurrentTenantIdentifierResolver { // raw type in Hibernate 6.3; generic from 6.4

    /**
     * Hibernate/Spring Data also open sessions during bootstrap (metadata checks) when no request thread exists,
     * so throwing here breaks startup. Instead return a sentinel tenant that owns no rows: a request without a
     * tenant sees nothing and writes nothing useful (fail-closed). A web filter should still reject such requests.
     */
    public static final String NO_TENANT = "__no_tenant__";

    @Override
    public String resolveCurrentTenantIdentifier() {
        String t = TenantContext.get();
        return t == null ? NO_TENANT : t;
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return false;
    }
}
