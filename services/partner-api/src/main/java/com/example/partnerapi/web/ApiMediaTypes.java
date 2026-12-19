package com.example.partnerapi.web;

/**
 * Media types used by the API beyond Spring's {@code MediaType} constants.
 */
public final class ApiMediaTypes {

    private ApiMediaTypes() {
    }

    /** RFC 7396 JSON Merge Patch: the only accepted {@code Content-Type} for {@code PATCH}. */
    public static final String MERGE_PATCH_JSON = "application/merge-patch+json";
}
