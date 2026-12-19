package com.example.partnerapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point of the Partner API: the externally-exposed REST service.
 *
 * <p>Run locally with an in-memory database:
 * <pre>{@code mvn -pl services/partner-api spring-boot:run}</pre>
 * then open {@code http://localhost:8110/swagger-ui.html}.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class PartnerApiApplication {

    /** @param args command-line arguments */
    public static void main(String[] args) {
        SpringApplication.run(PartnerApiApplication.class, args);
    }
}
