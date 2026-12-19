package com.example.partnerapi.job;

/**
 * Kinds of asynchronous job. Each type is exposed under its own resource path, so scopes and
 * ownership work exactly like any other resource (an import is only reachable via
 * {@code /v1/products/imports/{id}}, never via {@code /v1/reports/{id}}).
 */
public enum JobType {
    /** CSV export of orders: {@code /v1/reports}. */
    ORDER_REPORT("/v1/reports"),
    /** Bulk product creation from an uploaded CSV: {@code /v1/products/imports}. */
    PRODUCT_IMPORT("/v1/products/imports");

    private final String basePath;

    JobType(String basePath) {
        this.basePath = basePath;
    }

    /** @return collection path of this job type */
    public String basePath() {
        return basePath;
    }
}
