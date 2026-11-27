package com.fintech.boot;

import com.fintech.boot.p01_config.EnvironmentInfo;
import com.fintech.boot.p01_config.PaymentLimitsProperties;
import com.fintech.boot.p02_service.LimitCheckService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("dev")
class DevProfileTest {

    @Autowired PaymentLimitsProperties limits;
    @Autowired LimitCheckService limitCheckService;
    @Autowired EnvironmentInfo environmentInfo;
    @Autowired Clock clock;

    @Test
    void devProfileOverridesDefaults() {
        assertThat(limits.perTransaction()).isEqualByComparingTo("100.00");
        assertThat(limits.dailyPerCustomer()).isEqualByComparingTo("500.00");
        assertThat(limits.currency().getCurrencyCode()).isEqualTo("USD"); // inherited from default doc
        assertThat(environmentInfo.region()).isEqualTo("eu-west-1-dev");
        assertThat(environmentInfo.isProduction()).isFalse();
    }

    @Test
    void limitServiceUsesBigDecimalComparison() {
        assertThat(limitCheckService.withinPerTransactionLimit(new BigDecimal("100.000"))).isTrue();
        assertThat(limitCheckService.withinPerTransactionLimit(new BigDecimal("100.01"))).isFalse();
        assertThat(limitCheckService.withinPerTransactionLimit(BigDecimal.ZERO)).isFalse();
    }

    @Test
    void systemClockPresentOutsideTestProfile() {
        assertThat(clock).isNotNull();
    }
}
