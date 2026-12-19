package com.example.partnerapi.observability;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the request convention; Boot picks it up for {@code http.server.requests}. */
@Configuration
public class ObservabilityConfig {

    /**
     * @param partnerTag tag requests by partner (default true)
     * @return the convention
     */
    @Bean
    PartnerRequestObservationConvention partnerRequestObservationConvention(
            @Value("${partner-api.observability.partner-tag:true}") boolean partnerTag) {
        return new PartnerRequestObservationConvention(partnerTag);
    }
}
