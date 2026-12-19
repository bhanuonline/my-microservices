package com.example.partnerapi.security;

import com.example.partnerapi.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Architecture guard: every API handler must declare its access rule.
 *
 * <p>Fails the build when someone adds an endpoint and forgets {@code @PreAuthorize} (or an
 * explicit {@link PublicEndpoint}). Without this, a forgotten annotation on a {@code /v1}
 * method would still require a token, but <i>any</i> scope would do.
 */
@SpringBootTest
@Import(TestTokens.class)
class SecuredEndpointsTest {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mapping;

    @Test
    void everyApiHandlerDeclaresAnAccessRule() {
        List<String> unprotected = mapping.getHandlerMethods().values().stream()
                .filter(h -> h.getBeanType().getPackageName().startsWith("com.example.partnerapi.api"))
                .filter(h -> !h.hasMethodAnnotation(PreAuthorize.class) && !h.hasMethodAnnotation(PublicEndpoint.class))
                .map(HandlerMethod::toString)
                .toList();
        assertThat(unprotected).as("handlers without @PreAuthorize or @PublicEndpoint").isEmpty();
    }

    @Test
    void guardActuallyInspectsOurControllers() {
        long ours = mapping.getHandlerMethods().values().stream()
                .filter(h -> h.getBeanType().getPackageName().startsWith("com.example.partnerapi.api"))
                .count();
        assertThat(ours).isGreaterThanOrEqualTo(9);   // 6 product + root + 2 ops
    }
}
