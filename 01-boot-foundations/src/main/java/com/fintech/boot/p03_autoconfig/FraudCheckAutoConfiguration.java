package com.fintech.boot.p03_autoconfig;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * A starter-style auto-configuration.
 *
 * <ul>
 *   <li>{@code @AutoConfiguration} marks it as auto-config (ordered after user configs, deferred import).</li>
 *   <li>{@code @ConditionalOnProperty} lets ops switch the feature off with one property.</li>
 *   <li>{@code @ConditionalOnMissingBean} is the back-off: if the application defines its own
 *       {@link FraudChecker}, this default is skipped. Evaluated at bean-definition registration time, which is
 *       why it only works reliably inside auto-configuration classes.</li>
 * </ul>
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "fintech.fraud", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(FraudCheckProperties.class)
public class FraudCheckAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(FraudChecker.class)
    public FraudChecker thresholdFraudChecker(FraudCheckProperties props) {
        return new ThresholdFraudChecker(props.reviewThreshold());
    }
}
