package com.example.partnerapi.config;

import com.example.partnerapi.error.ProblemDetails;
import com.example.partnerapi.web.ApiDeprecated;
import com.example.partnerapi.web.DeprecationInterceptor;
import com.example.partnerapi.web.RequestBodyLimitFilter;

import com.fasterxml.jackson.core.StreamReadConstraints;
import io.micrometer.core.instrument.MeterRegistry;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Clock;

/**
 * Request-level hardening that is not security <i>per se</i> but limits what one client can
 * cost the service (OWASP API4), plus the API lifecycle signals (API9).
 */
@Configuration
public class WebHardeningConfig {

    /**
     * Body size cap. It runs right after {@code RequestIdFilter} and before Spring Security, so an
     * oversized body is refused before any token is validated or any byte is parsed.
     *
     * @param properties limits
     * @param problems   problem writer
     * @return the registration
     */
    @Bean
    FilterRegistrationBean<RequestBodyLimitFilter> requestBodyLimitFilter(PartnerApiProperties properties,
                                                                          ProblemDetails problems) {
        FilterRegistrationBean<RequestBodyLimitFilter> reg = new FilterRegistrationBean<>(
                new RequestBodyLimitFilter(properties.limits().maxBodySize().toBytes(), problems));
        reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return reg;
    }

    /**
     * Parser limits: a 10 KB body of 5,000 nested {@code [} can exhaust the stack, and a single
     * huge string or number is a cheap way to burn CPU. Violations become 400 problems.
     *
     * @param properties limits
     * @return customizer for Boot's ObjectMapper
     */
    @Bean
    Jackson2ObjectMapperBuilderCustomizer jsonReadLimits(PartnerApiProperties properties) {
        StreamReadConstraints constraints = StreamReadConstraints.builder()
                .maxNestingDepth(properties.limits().maxJsonDepth())
                .maxStringLength(properties.limits().maxJsonStringLength())
                .maxNumberLength(64)
                .build();
        return builder -> builder.postConfigurer(mapper -> mapper.getFactory().setStreamReadConstraints(constraints));
    }

    /** @return the time source; tests replace it to travel past a sunset */
    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * @param clock    time source
     * @param settings brownout windows
     * @param problems problem writer
     * @param registry metrics
     * @return registers {@link DeprecationInterceptor}
     */
    @Bean
    WebMvcConfigurer deprecationHeaders(Clock clock, DeprecationSettings settings, ProblemDetails problems, MeterRegistry registry) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry1) {
                registry1.addInterceptor(new DeprecationInterceptor(clock, settings, problems, registry));
            }
        };
    }

    /**
     * Documents {@link ApiDeprecated} operations in every OpenAPI group: {@code deprecated: true},
     * the dates and migration link in the description, the {@code Deprecation}/{@code Sunset}
     * headers on success responses, and the {@code 410} they will answer after the sunset.
     *
     * @return the customizer
     */
    @Bean
    GlobalOperationCustomizer deprecatedOperations() {
        return (operation, handler) -> {
            ApiDeprecated d = DeprecationInterceptor.find(handler);
            if (d == null) {
                return operation;
            }
            operation.setDeprecated(true);
            String note = "**Deprecated since %s; removed on %s.** Migration: %s".formatted(d.since(), d.sunset(), d.link());
            operation.setDescription(operation.getDescription() == null ? note : note + "\n\n" + operation.getDescription());
            if (operation.getResponses() != null) {
                operation.getResponses().forEach((status, response) -> {
                    if (status.startsWith("2") && response.get$ref() == null) {
                        response.addHeaderObject("Deprecation", new io.swagger.v3.oas.models.headers.Header()
                                .description("RFC 9745: when this endpoint was deprecated (`@<epoch seconds>`)")
                                .schema(new io.swagger.v3.oas.models.media.StringSchema().example("@1797552000")));
                        response.addHeaderObject("Sunset", new io.swagger.v3.oas.models.headers.Header()
                                .description("RFC 8594: when it stops working (HTTP-date)")
                                .schema(new io.swagger.v3.oas.models.media.StringSchema().example("Wed, 30 Jun 2027 00:00:00 GMT")));
                    }
                });
                operation.getResponses().addApiResponse("410", new io.swagger.v3.oas.models.responses.ApiResponse()
                        .description("Retired: after the sunset date, or during a planned brownout (`GEN-410-001`)")
                        .content(new io.swagger.v3.oas.models.media.Content().addMediaType("application/problem+json",
                                new io.swagger.v3.oas.models.media.MediaType().schema(
                                        new io.swagger.v3.oas.models.media.Schema<>().$ref("#/components/schemas/Problem")))));
            }
            return operation;
        };
    }
}
