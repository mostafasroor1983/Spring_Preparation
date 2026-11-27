package com.fintech.boot;

import com.fintech.boot.p03_autoconfig.FraudCheckAutoConfiguration;
import com.fintech.boot.p03_autoconfig.FraudChecker;
import com.fintech.boot.p03_autoconfig.ThresholdFraudChecker;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The canonical way to test auto-configuration: {@link ApplicationContextRunner} spins up a minimal context per
 * scenario in milliseconds, no {@code @SpringBootTest} needed.
 */
class FraudCheckAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(FraudCheckAutoConfiguration.class));

    @Test
    void registersDefaultCheckerWhenNothingElseIsDefined() {
        runner.run(ctx -> {
            assertThat(ctx).hasSingleBean(FraudChecker.class);
            assertThat(ctx.getBean(FraudChecker.class)).isInstanceOf(ThresholdFraudChecker.class);
            assertThat(ctx.getBean(FraudChecker.class).check(new BigDecimal("10000.00")))
                    .isEqualTo(FraudChecker.Decision.REVIEW);
        });
    }

    @Test
    void bindsThresholdFromProperties() {
        runner.withPropertyValues("fintech.fraud.review-threshold=50.00").run(ctx ->
                assertThat(ctx.getBean(FraudChecker.class).check(new BigDecimal("49.99")))
                        .isEqualTo(FraudChecker.Decision.APPROVE));
    }

    @Test
    void backsOffWhenUserDefinesTheirOwnBean() {
        runner.withUserConfiguration(CustomCheckerConfig.class).run(ctx -> {
            assertThat(ctx).hasSingleBean(FraudChecker.class);
            assertThat(ctx.getBean(FraudChecker.class).name()).isEqualTo("ml-model");
        });
    }

    @Test
    void disabledByProperty() {
        runner.withPropertyValues("fintech.fraud.enabled=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(FraudChecker.class));
    }

    @Configuration
    static class CustomCheckerConfig {
        @Bean
        FraudChecker mlChecker() {
            return new FraudChecker() {
                @Override public Decision check(BigDecimal amount) { return Decision.APPROVE; }
                @Override public String name() { return "ml-model"; }
            };
        }
    }
}
