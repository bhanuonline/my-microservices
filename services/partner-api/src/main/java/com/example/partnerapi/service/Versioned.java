package com.example.partnerapi.service;

import com.example.partnerapi.web.ETags;

/**
 * A representation plus the version it was produced from, so the controller can emit an
 * {@code ETag} without the version leaking into the JSON body.
 *
 * @param body    the representation
 * @param version entity version at the time of reading/writing
 * @param <T>     representation type
 */
public record Versioned<T>(T body, long version) {

    /** @return the strong ETag for {@link #version()} */
    public String etag() {
        return ETags.of(version);
    }
}
