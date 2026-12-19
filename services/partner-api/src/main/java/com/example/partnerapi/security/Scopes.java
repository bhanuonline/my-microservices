package com.example.partnerapi.security;

/**
 * OAuth2 scopes understood by the Partner API, and ready-made {@code @PreAuthorize} expressions.
 *
 * <p>Scopes are coarse, per-resource and split read/write ({@code resource.action}), so a
 * partner can be given read-only access. Spring maps each scope in the token's {@code scope}
 * claim to a {@code SCOPE_<scope>} authority.
 *
 * <p>Scopes say <i>what kind of operation</i> a client may perform; <b>which records</b> it may
 * touch is decided separately by ownership (see {@link CurrentPartner}). Both checks are needed:
 * a valid {@code products.write} token must still not modify another partner's product.
 */
public final class Scopes {

    private Scopes() {
    }

    /** Read products. */
    public static final String PRODUCTS_READ = "products.read";
    /** Create, update and delete products. */
    public static final String PRODUCTS_WRITE = "products.write";

    /** Read orders. */
    public static final String ORDERS_READ = "orders.read";
    /** Place orders and perform order actions (cancel, ship, deliver). */
    public static final String ORDERS_WRITE = "orders.write";

    /** Generate, download and delete order reports. */
    public static final String REPORTS_READ = "reports.read";

    /** Register and manage webhook subscriptions, read their delivery log. */
    public static final String WEBHOOKS_MANAGE = "webhooks.manage";

    /** {@code @PreAuthorize} expression requiring {@link #WEBHOOKS_MANAGE}. */
    public static final String HAS_WEBHOOKS_MANAGE = "hasAuthority('SCOPE_webhooks.manage')";

    /** {@code @PreAuthorize} expression requiring {@link #REPORTS_READ}. */
    public static final String HAS_REPORTS_READ = "hasAuthority('SCOPE_reports.read')";

    /** {@code @PreAuthorize} expression requiring {@link #ORDERS_READ}. */
    public static final String HAS_ORDERS_READ = "hasAuthority('SCOPE_orders.read')";
    /** {@code @PreAuthorize} expression requiring {@link #ORDERS_WRITE}. */
    public static final String HAS_ORDERS_WRITE = "hasAuthority('SCOPE_orders.write')";

    /** {@code @PreAuthorize} expression requiring {@link #PRODUCTS_READ}. */
    public static final String HAS_PRODUCTS_READ = "hasAuthority('SCOPE_products.read')";
    /** {@code @PreAuthorize} expression requiring {@link #PRODUCTS_WRITE}. */
    public static final String HAS_PRODUCTS_WRITE = "hasAuthority('SCOPE_products.write')";

    /** Basic-auth role for read-only operator endpoints. */
    public static final String HAS_ROLE_OPS = "hasRole('OPS')";
    /** Basic-auth role for state-changing operator endpoints. */
    public static final String HAS_ROLE_OPS_ADMIN = "hasRole('OPS_ADMIN')";
}
