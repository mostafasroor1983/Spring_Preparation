package com.fintech.boot;

import com.fintech.boot.p03_autoconfig.FraudChecker;
import com.fintech.boot.p01_config.EnvironmentInfo;
import com.fintech.boot.p01_config.PaymentLimitsProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("prod")
class ProdProfileTest {

    @Autowired PaymentLimitsProperties limits;
    @Autowired EnvironmentInfo environmentInfo;
    @Autowired FraudChecker fraudChecker;

    @Test
    void prodLimitsAndRegion() {
        assertThat(limits.perTransaction()).isEqualByComparingTo("25000.00");
        assertThat(environmentInfo.isProduction()).isTrue();
        assertThat(environmentInfo.activeProfiles()).containsExactly("prod");
    }

    @Test
    void moneyBindsWithTheScaleWrittenInYaml() {
        // equals() (not compareTo) also checks scale: unquoted YAML 25000.00 is a float and would bind as 25000.0
        assertThat(limits.perTransaction()).isEqualTo(new BigDecimal("25000.00"));
        assertThat(limits.dailyPerCustomer()).isEqualTo(new BigDecimal("100000.00"));
    }

    @Test
    void autoConfiguredFraudCheckerPicksUpProdThreshold() {
        assertThat(fraudChecker.check(new BigDecimal("5000.00"))).isEqualTo(FraudChecker.Decision.REVIEW);
        assertThat(fraudChecker.check(new BigDecimal("4999.99"))).isEqualTo(FraudChecker.Decision.APPROVE);
    }
}
