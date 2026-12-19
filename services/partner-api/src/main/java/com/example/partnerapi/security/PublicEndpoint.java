package com.example.partnerapi.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a handler method as <b>intentionally</b> reachable without authentication.
 *
 * <p>Every API handler must carry either {@code @PreAuthorize} or this annotation, which
 * {@code SecuredEndpointsTest} enforces. Opening an endpoint is therefore a visible,
 * reviewable decision rather than an omission. The filter chain must also permit the path;
 * this annotation documents that intent and removes the security requirement from the
 * OpenAPI operation.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface PublicEndpoint {
}
