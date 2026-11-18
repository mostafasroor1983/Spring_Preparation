package com.fintech.fixtures; // outside the @SpringBootApplication scan root on purpose

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** proxyBeanMethods=false ("lite" mode, same as @Bean on a @Component): a() is a plain Java call. */
@Configuration(proxyBeanMethods = false)
public class LiteConfig {
    @Bean FullConfig.A a() { return new FullConfig.A(); }
    @Bean FullConfig.B b() { return new FullConfig.B(a()); }
}
