package com.example.partnergateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Edge gateway for the Partner API: partners call this; it forwards to partner-api. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class PartnerGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(PartnerGatewayApplication.class, args);
    }
}
