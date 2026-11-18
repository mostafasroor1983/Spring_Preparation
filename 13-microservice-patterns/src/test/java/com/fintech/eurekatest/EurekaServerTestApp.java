package com.fintech.eurekatest;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.netflix.eureka.server.EnableEurekaServer;

/** In-process Eureka registry for the discovery test (separate package so nothing else is scanned). */
@SpringBootApplication
@EnableEurekaServer
public class EurekaServerTestApp {
}
