package com.fintech.gatewaytest;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Empty Boot app: with spring-cloud-starter-gateway-mvc on the classpath (-Pgateway) the routes come entirely
 * from properties, so this class compiles without the gateway jar.
 */
@SpringBootApplication
public class GatewayTestApp {
}
