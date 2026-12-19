package com.example.partnerapi.sdk;

/**
 * A representation and its {@code ETag}. Keep the ETag: updates and deletes need it as
 * {@code If-Match}, and it is valid in both API versions.
 *
 * @param value the resource
 * @param etag  its entity tag, e.g. {@code "3"} (quotes included)
 * @param <T>   resource type
 */
public record Versioned<T>(T value, String etag) {
}
