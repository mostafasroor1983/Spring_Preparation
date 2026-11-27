package com.fintech.db.p04_chaos;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/** Enabled with fintech.chaos.enabled=true (tests only). Wraps the primary DataSource bean. */
@Configuration
@ConditionalOnProperty(prefix = "fintech.chaos", name = "enabled", havingValue = "true")
public class ChaosConfig {

    @Bean
    static BeanPostProcessor chaosDataSourceWrapper() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if ("dataSource".equals(beanName) && bean instanceof DataSource ds && !(bean instanceof ChaosDataSource)) {
                    return new ChaosDataSource(ds);
                }
                return bean;
            }
        };
    }
}
