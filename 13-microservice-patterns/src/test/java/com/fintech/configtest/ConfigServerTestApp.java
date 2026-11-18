package com.fintech.configtest;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.config.server.EnableConfigServer;

/** In-process Spring Cloud Config Server with the "native" (classpath) backend instead of Git. */
@SpringBootApplication
@EnableConfigServer
public class ConfigServerTestApp {
}
