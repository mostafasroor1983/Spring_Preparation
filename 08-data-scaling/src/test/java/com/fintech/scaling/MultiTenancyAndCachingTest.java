package com.fintech.scaling;

import com.fintech.scaling.p01_caching.FxRateService;
import com.fintech.scaling.p04_tenancy.TenantAccount;
import com.fintech.scaling.p04_tenancy.TenantAccountRepository;
import com.fintech.scaling.p04_tenancy.TenantContext;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class MultiTenancyAndCachingTest {

    @Autowired TenantAccountRepository tenantAccounts;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired FxRateService fx;
    @Autowired CacheManager cacheManager;

    @AfterEach
    void clear() { TenantContext.clear(); }

    @Test
    void tenantsNeverSeeEachOthersRows() {
        String owner = "owner-" + UUID.randomUUID();
        TenantContext.set("bank-a");
        tx.executeWithoutResult(s -> tenantAccounts.save(new TenantAccount(owner, new BigDecimal("100"))));
        TenantContext.set("bank-b");
        tx.executeWithoutResult(s -> tenantAccounts.save(new TenantAccount(owner, new BigDecimal("200"))));

        TenantContext.set("bank-a");
        List<TenantAccount> a = tx.execute(s -> tenantAccounts.findByOwner(owner));
        assertThat(a).hasSize(1);
        assertThat(a.get(0).getTenant()).isEqualTo("bank-a");           // set by Hibernate, not by our code
        assertThat(a.get(0).getBalance()).isEqualByComparingTo("100");

        Long bId = jdbc.queryForObject("select id from tenant_accounts where owner = ? and tenant = 'bank-b'", Long.class, owner);
        java.util.Optional<TenantAccount> rawById = tx.execute(s -> tenantAccounts.findById(bId));
        assertThat(rawById).isPresent();                                     // GOTCHA: em.find() is NOT tenant-filtered in Hibernate 6.3
        java.util.Optional<TenantAccount> guarded = tx.execute(s -> tenantAccounts.findByIdForCurrentTenant(bId));
        assertThat(guarded).isEmpty();                                       // explicit guard closes the hole
        assertThat(jdbc.queryForObject("select count(*) from tenant_accounts where owner = ?", Integer.class, owner)).isEqualTo(2);
    }

    @Test
    void missingTenantFailsClosed() {
        String owner = "owner-" + UUID.randomUUID();
        TenantContext.set("bank-a");
        tx.executeWithoutResult(s -> tenantAccounts.save(new TenantAccount(owner, new BigDecimal("1"))));
        TenantContext.clear();                                                   // e.g. a background job that forgot to bind
        List<TenantAccount> unbound = tx.execute(s -> tenantAccounts.findByOwner(owner));
        assertThat(unbound).isEmpty();                                            // sentinel tenant owns nothing
        assertThat(jdbc.queryForObject("select count(*) from tenant_accounts where owner = ?", Integer.class, owner)).isEqualTo(1);
    }

    @Test
    void cacheAsideHitsMissesTtlAndWriteThrough() throws Exception {
        fx.invalidateAll();
        fx.resetCounters();
        assertThat(fx.rate("EURUSD")).isEqualByComparingTo("1.0850");
        fx.rate("EURUSD");
        fx.rate("EURUSD");
        assertThat(fx.upstreamCalls()).isEqualTo(1);                               // 1 miss, 2 hits

        fx.publish("EURUSD", new BigDecimal("1.0900"));                            // @CachePut: no stale window
        assertThat(fx.rate("EURUSD")).isEqualByComparingTo("1.0900");
        assertThat(fx.upstreamCalls()).isEqualTo(1);

        Thread.sleep(2200);                                                        // expireAfterWrite=2s
        fx.rate("EURUSD");
        assertThat(fx.upstreamCalls()).isEqualTo(2);                               // TTL expired -> reload

        assertThatThrownBy(() -> fx.rate("NOPE")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fx.rate("NOPE")).isInstanceOf(IllegalArgumentException.class);
        assertThat(fx.upstreamCalls()).isEqualTo(4);                               // exceptions are never cached

        CacheStats stats = ((CaffeineCache) cacheManager.getCache("fx-rates")).getNativeCache().stats();
        assertThat(stats.hitCount()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void syncTrueCollapsesConcurrentMissesIntoOneLoad() {
        fx.invalidateAll();
        fx.resetCounters();
        fx.setUpstreamLatencyMs(200);
        try {
            List<CompletableFuture<BigDecimal>> fs = IntStream.range(0, 20)
                    .mapToObj(i -> CompletableFuture.supplyAsync(() -> fx.rate("GBPUSD"))).toList();
            fs.forEach(CompletableFuture::join);
            assertThat(fx.upstreamCalls()).isEqualTo(1);   // stampede protection
        } finally {
            fx.setUpstreamLatencyMs(0);
        }
    }
}
