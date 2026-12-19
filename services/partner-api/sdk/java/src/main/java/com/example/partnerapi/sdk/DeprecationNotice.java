package com.example.partnerapi.sdk;

/**
 * The API told us an endpoint is deprecated (RFC 9745 {@code Deprecation}, RFC 8594 {@code Sunset}).
 *
 * @param method      HTTP method
 * @param path        path with ids replaced by {@code {id}}
 * @param deprecation {@code Deprecation} header ({@code @<epoch seconds>})
 * @param sunset      {@code Sunset} header (HTTP-date), or null
 * @param link        migration notes URL, or null
 */
public record DeprecationNotice(String method, String path, String deprecation, String sunset, String link) {
}
