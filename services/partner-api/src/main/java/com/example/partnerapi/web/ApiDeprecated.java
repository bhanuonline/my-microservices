package com.example.partnerapi.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an endpoint as deprecated: the <b>lifecycle signal</b> half of the versioning policy
 * (OWASP API9: improper inventory management).
 *
 * <p>Every response from an annotated handler carries:
 * <pre>
 * Deprecation: @1782864000                                  (RFC 9745: since when)
 * Sunset: Wed, 30 Jun 2027 00:00:00 GMT                     (RFC 8594: when it stops working)
 * Link: &lt;https://…/docs/migrations/x&gt;; rel="deprecation"   (where to read about it)
 * </pre>
 * and the OpenAPI operation is marked {@code deprecated: true}. Partners can alert on these
 * headers automatically. Policy: at least 6 months between {@code since} and {@code sunset};
 * after the sunset the endpoint answers {@code 410 Gone}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface ApiDeprecated {

    /** @return ISO date the endpoint was deprecated, e.g. {@code 2026-12-31} */
    String since();

    /** @return ISO date the endpoint will be removed */
    String sunset();

    /** @return URL of the migration notes */
    String link();
}
