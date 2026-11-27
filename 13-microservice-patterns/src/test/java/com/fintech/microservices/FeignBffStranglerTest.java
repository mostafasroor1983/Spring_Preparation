package com.fintech.microservices;

import com.fintech.microservices.p01_ledger.LedgerServiceApplication;
import com.fintech.microservices.p02_payments.PaymentsApplication;
import com.fintech.microservices.p02_payments.p04_bff.MobileBffController.MobileAccountSummary;
import com.fintech.microservices.p02_payments.p02_client.AccountNotFoundException;
import com.fintech.microservices.p02_payments.p02_client.LedgerClient;
import com.fintech.microservices.p02_payments.p01_domain.Account;
import com.fintech.microservices.p02_payments.p05_strangler.AccountQueryFacade;
import com.fintech.microservices.p02_payments.p05_strangler.StranglerRouter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Two real services over HTTP: ledger-service (provider) and payments-service (Feign consumer + BFF + strangler). */
class FeignBffStranglerTest {

    static ConfigurableApplicationContext ledger, payments;
    static RestClient bff;

    @BeforeAll
    static void start() {
        ledger = Apps.start(LedgerServiceApplication.class, "ledger", Map.of());
        payments = Apps.start(PaymentsApplication.class, "payments", Map.of(
                // Static service registry: what Eureka/Kubernetes would provide (see EurekaDiscoveryTest).
                "spring.cloud.discovery.client.simple.instances.ledger-service[0].uri", "http://localhost:" + Apps.port(ledger)));
        bff = RestClient.create("http://localhost:" + Apps.port(payments));
    }

    @AfterAll
    static void stop() {
        payments.close();
        ledger.close();
    }

    @Test
    void feignResolvesLogicalServiceNameAndDecodesBigDecimalMoney() {
        LedgerClient client = payments.getBean(LedgerClient.class);
        LedgerClient.AccountDto a = client.account("ACC-1");
        assertThat(a.balance()).isEqualByComparingTo("125.50");
        assertThat(client.transactions("ACC-1")).hasSize(4);
        assertThatThrownBy(() -> client.account("ACC-404")).isInstanceOf(AccountNotFoundException.class); // ErrorDecoder
    }

    @Test
    void bffAggregatesAndShapesForTheMobileScreen() {
        MobileAccountSummary s = bff.get().uri("/bff/mobile/accounts/ACC-1").retrieve().body(MobileAccountSummary.class);
        assertThat(s.displayBalance()).isEqualTo("EUR 125.50");
        assertThat(s.recent()).extracting(r -> r.label()).containsExactly("Refund", "Bus", "Salary");   // newest 3 only
        assertThat(s.recent().get(1).amount()).isEqualTo("EUR -4.50");
        assertThat(s.degraded()).isFalse();
    }

    @Test
    void failureInjection_bffDegradesWhenANonCriticalDownstreamFails() {
        MobileAccountSummary s = bff.get().uri("/bff/mobile/accounts/ACC-TXFAIL").retrieve().body(MobileAccountSummary.class);
        assertThat(s.displayBalance()).isEqualTo("EUR 10.00");
        assertThat(s.recent()).isEmpty();
        assertThat(s.degraded()).isTrue();
        assertThat(s.warnings()).containsExactly("recent transactions unavailable");
    }

    @Test
    void failureInjection_slowDownstreamIsCutByFeignReadTimeout() {
        long start = System.nanoTime();
        MobileAccountSummary s = bff.get().uri("/bff/mobile/accounts/ACC-SLOW").retrieve().body(MobileAccountSummary.class);
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertThat(s.degraded()).isTrue();
        assertThat(ms).isLessThan(1_800);                                       // 800 ms read timeout, not the 2 s sleep
    }

    @Test
    void bffPropagatesNotFoundForTheCriticalCall() {
        assertThatThrownBy(() -> bff.get().uri("/bff/mobile/accounts/ACC-404").retrieve().body(String.class))
                .isInstanceOf(HttpClientErrorException.NotFound.class);
    }

    @Test
    void stranglerRoutesByMigrationPlanStickyPerCustomer() {
        StranglerRouter router = payments.getBean(StranglerRouter.class);
        assertThat(router.route("balance", "anyone")).isEqualTo(StranglerRouter.Target.MODERN);      // fully migrated
        assertThat(router.route("statements", "anyone")).isEqualTo(StranglerRouter.Target.LEGACY);   // not started
        long modern = IntStream.range(0, 10_000).filter(i -> router.route("transfers", "cust-" + i) == StranglerRouter.Target.MODERN).count();
        assertThat(modern).isBetween(1_500L, 2_500L);                                                // ~20 % rollout
        assertThat(router.route("transfers", "cust-42")).isEqualTo(router.route("transfers", "cust-42")); // sticky

        AccountQueryFacade facade = payments.getBean(AccountQueryFacade.class);
        Account viaModern = facade.account("balance", "c1", "ACC-1", "ACC-123");
        Account viaLegacy = facade.account("statements", "c1", "ACC-1", "ACC-123");
        assertThat(viaModern.source()).isEqualTo("ledger-service");
        assertThat(viaLegacy.source()).isEqualTo("legacy-core");
        assertThat(viaModern.balance()).isEqualByComparingTo(viaLegacy.balance());                  // same answer, same model
        assertThat(viaModern.currency()).isEqualTo(viaLegacy.currency());
    }
}
