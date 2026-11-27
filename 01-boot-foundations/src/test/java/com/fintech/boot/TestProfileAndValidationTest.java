package com.fintech.boot;

import com.fintech.boot.p01_config.PaymentLimitsProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesBindException;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class TestProfileAndValidationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(PropsConfig.class);

    @Test
    void negativeLimitFailsStartup() {
        runner.withPropertyValues(
                "fintech.limits.per-transaction=-1",
                "fintech.limits.daily-per-customer=10",
                "fintech.limits.currency=EUR")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .hasRootCauseInstanceOf(org.springframework.boot.context.properties.bind.validation.BindValidationException.class);
                    assertThat(ctx.getStartupFailure()).isInstanceOf(ConfigurationPropertiesBindException.class);
                });
    }

    @Test
    void missingCurrencyFailsStartup() {
        runner.withPropertyValues(
                "fintech.limits.per-transaction=1",
                "fintech.limits.daily-per-customer=10")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void validPropertiesBind() {
        runner.withPropertyValues(
                "fintech.limits.per-transaction=1.50",
                "fintech.limits.daily-per-customer=10",
                "fintech.limits.currency=GBP")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getBean(PaymentLimitsProperties.class).perTransaction()).isEqualByComparingTo("1.50");
                    assertThat(ctx.getBean(PaymentLimitsProperties.class).currency().getCurrencyCode()).isEqualTo("GBP");
                });
    }

    @Configuration
    @EnableConfigurationProperties(PaymentLimitsProperties.class)
    static class PropsConfig {}
}
