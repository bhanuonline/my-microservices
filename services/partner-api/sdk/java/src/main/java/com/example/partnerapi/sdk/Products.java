package com.example.partnerapi.sdk;

import com.example.partnerapi.sdk.v2.api.ProductsApi;
import com.example.partnerapi.sdk.v2.client.ApiResponse;
import com.example.partnerapi.sdk.v2.model.CreateProductRequest;
import com.example.partnerapi.sdk.v2.model.CursorPageProduct;
import com.example.partnerapi.sdk.v2.model.Product;
import com.example.partnerapi.sdk.v2.model.ProductPatch;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Products, on API v2 (v1 products are deprecated). Money is {@code amountMinor} + currency.
 * <pre>{@code
 * Versioned<Product> p = sdk.products().get(id);
 * ProductPatch patch = new ProductPatch().price(new MoneyPatch().amountMinor(119900L));
 * p = sdk.products().update(id, p.etag(), patch);          // only price changes
 * sdk.products().list(ProductFilter.all().status("ACTIVE")).forEach(...);
 * }</pre>
 */
public final class Products {

    /**
     * Listing filters (all optional).
     *
     * @param status   statuses
     * @param category exact category
     * @param q        name contains
     * @param currency ISO 4217 code
     * @param pageSize items per request, 1..100
     */
    public record ProductFilter(List<String> status, String category, String q, String currency, int pageSize) {

        /** @return no filters, 100 per page */
        public static ProductFilter all() {
            return new ProductFilter(null, null, null, null, 100);
        }

        /** @param s statuses @return a copy */
        public ProductFilter status(String... s) { return new ProductFilter(List.of(s), category, q, currency, pageSize); }
        /** @param c category @return a copy */
        public ProductFilter category(String c) { return new ProductFilter(status, c, q, currency, pageSize); }
        /** @param text name contains @return a copy */
        public ProductFilter nameContains(String text) { return new ProductFilter(status, category, text, currency, pageSize); }
        /** @param c currency @return a copy */
        public ProductFilter currency(String c) { return new ProductFilter(status, category, q, c, pageSize); }
        /** @param n page size @return a copy */
        public ProductFilter pageSize(int n) { return new ProductFilter(status, category, q, currency, n); }
    }

    private final ProductsApi api;

    Products(ProductsApi api) {
        this.api = api;
    }

    /**
     * @param id product id
     * @return the product and its ETag
     * @throws ProblemException {@code PRD-404-001} if absent or not yours
     */
    public Versioned<Product> get(UUID id) {
        ApiResponse<Product> r = Calls.call(() -> api.getProductWithHttpInfo(id, null));
        return new Versioned<>(r.getData(), Calls.etag(r.getHeaders()));
    }

    /**
     * Conditional GET: cheap polling.
     *
     * @param id   product id
     * @param etag the ETag you hold
     * @return empty if unchanged (304), else the new state
     */
    public Optional<Versioned<Product>> getIfChanged(UUID id, String etag) {
        try {
            ApiResponse<Product> r = Calls.call(() -> api.getProductWithHttpInfo(id, etag));
            return Optional.of(new Versioned<>(r.getData(), Calls.etag(r.getHeaders())));
        } catch (ProblemException e) {
            if (e.status() == 304) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /**
     * Creates a product. Not retried automatically (a POST without an idempotency key).
     *
     * @param request new product
     * @return the product and its ETag
     */
    public Versioned<Product> create(CreateProductRequest request) {
        ApiResponse<Product> r = Calls.call(() -> api.createProductWithHttpInfo(request));
        return new Versioned<>(r.getData(), Calls.etag(r.getHeaders()));
    }

    /**
     * Merge patch: only the members set on {@code patch} are sent. To clear the description,
     * {@code patch.description(null)}. Safe to retry (conditional on the ETag).
     *
     * @param id      product id
     * @param ifMatch the ETag you read
     * @param patch   members to change
     * @return the new state and ETag
     * @throws ProblemException {@code GEN-412-001} if someone changed it since you read it
     */
    public Versioned<Product> update(UUID id, String ifMatch, ProductPatch patch) {
        ApiResponse<Product> r = Calls.call(() -> api.updateProductWithHttpInfo(id, ifMatch, patch));
        return new Versioned<>(r.getData(), Calls.etag(r.getHeaders()));
    }

    /**
     * @param id      product id
     * @param ifMatch the ETag you read
     */
    public void delete(UUID id, String ifMatch) {
        Calls.call(() -> api.deleteProductWithHttpInfo(id, ifMatch));
    }

    /**
     * Every matching product, newest first. Lazy: pages are requested while you consume.
     *
     * @param filter filters
     * @return the products
     */
    public Stream<Product> list(ProductFilter filter) {
        return Cursors.stream(
                cursor -> Calls.call(() -> api.listProducts(filter.pageSize(), cursor, filter.status(), filter.category(), filter.q(), filter.currency())),
                CursorPageProduct::getData,
                page -> page.getPage() == null ? null : page.getPage().getNextCursor());
    }
}
