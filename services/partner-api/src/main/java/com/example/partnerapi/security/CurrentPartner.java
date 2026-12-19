package com.example.partnerapi.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Injects the authenticated partner's id (the token's {@code client_id}) into a controller
 * method parameter of type {@code String}:
 *
 * <pre>{@code
 * public ProductResponse get(@PathVariable UUID id, @CurrentPartner String partnerId)
 * }</pre>
 *
 * <p>The partner id is <b>only</b> ever taken from the validated token, never from a path,
 * query parameter, header or body: letting the client name the tenant is the classic
 * broken object-level authorization flaw (OWASP API1). Services scope every query by it, so
 * another partner's record simply does not exist (404) for the caller.
 *
 * <p>Resolved by {@link CurrentPartnerArgumentResolver}; hidden from the OpenAPI document.
 */
@Documented
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface CurrentPartner {
}
