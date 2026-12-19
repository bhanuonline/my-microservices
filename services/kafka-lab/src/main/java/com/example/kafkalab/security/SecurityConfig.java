package com.example.kafkalab.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Phase 10 wiring. */
@Configuration
public class SecurityConfig {

    /** static: BeanPostProcessors must not force early creation of their declaring @Configuration. */
    @Bean
    public static KafkaSecurityPostProcessor kafkaSecurityPostProcessor() {
        return new KafkaSecurityPostProcessor();
    }
}
