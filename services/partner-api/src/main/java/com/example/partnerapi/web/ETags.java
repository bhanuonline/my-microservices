package com.example.partnerapi.web;

import com.example.partnerapi.error.Exceptions.PreconditionFailedException;
import com.example.partnerapi.error.Exceptions.PreconditionRequiredException;
import org.springframework.http.HttpHeaders;

/**
 * ETag creation and {@code If-Match} enforcement (RFC 9110 §13) for optimistic concurrency.
 *
 * <p>The ETag is the entity's JPA {@code @Version}, quoted: {@code "3"}. That makes it a
 * <i>strong</i> validator that changes on every write, so it serves two purposes:
 * <ul>
 *   <li><b>Caching</b> – {@code GET} with {@code If-None-Match} returns {@code 304 Not Modified}.
 *       Spring MVC does this automatically when a 200 {@code ResponseEntity} carries an ETag.</li>
 *   <li><b>Lost-update protection</b> – {@code PUT}/{@code PATCH}/{@code DELETE} must send
 *       {@code If-Match}. Without it they get {@code 428 Precondition Required}; with a stale
 *       value, {@code 412 Precondition Failed}.</li>
 * </ul>
 * Requiring {@code If-Match} (rather than making it optional) is a deliberate choice for an
 * external API: partners integrating "blind" overwrites is the most common source of data loss.
 */
public final class ETags {

    private ETags() {
    }

    /**
     * @param version entity version
     * @return strong ETag value including quotes, e.g. {@code "3"}
     */
    public static String of(long version) {
        return "\"" + version + "\"";
    }

    /**
     * Verifies an {@code If-Match} header against the current version.
     *
     * @param ifMatch        raw header value; may be {@code null}
     * @param currentVersion the resource's current version
     * @throws PreconditionRequiredException if the header is absent or blank (428)
     * @throws PreconditionFailedException   if no listed ETag matches (412)
     */
    public static void requireMatch(String ifMatch, long currentVersion) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PreconditionRequiredException(HttpHeaders.IF_MATCH);
        }
        String current = of(currentVersion);
        for (String candidate : ifMatch.split(",")) {
            String tag = candidate.trim();
            // "*" matches any current representation. Weak tags (W/"..") never match:
            // If-Match uses strong comparison.
            if (tag.equals("*") || tag.equals(current)) {
                return;
            }
        }
        throw new PreconditionFailedException(current);
    }
}
