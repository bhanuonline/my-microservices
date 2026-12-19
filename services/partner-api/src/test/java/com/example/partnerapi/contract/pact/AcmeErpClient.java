package com.example.partnerapi.contract.pact;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * A partner's integration client, written the way Acme's ERP team would: it reads only the
 * fields it needs. Its Pact test records exactly those needs, so the provider learns which parts
 * of the contract are actually used.
 */
public class AcmeErpClient {

    /** What the ERP keeps from a product. */
    public record Product(UUID id, String sku, BigDecimal price, String currency, int stock, String etag) {
    }

    /** What the ERP keeps from an order. */
    public record Order(UUID id, String status, BigDecimal total, String location) {
    }

    /** A problem the ERP reacts to (it branches on errorCode only). */
    public static class ApiProblem extends RuntimeException {
        private final int status;
        private final String errorCode;

        ApiProblem(int status, String errorCode) {
            super(status + " " + errorCode);
            this.status = status;
            this.errorCode = errorCode;
        }

        /** @return HTTP status */
        public int status() {
            return status;
        }

        /** @return the stable error code */
        public String errorCode() {
            return errorCode;
        }
    }

    private final String base;
    private final Supplier<String> token;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    /**
     * @param base  API base URL
     * @param token current access token
     */
    public AcmeErpClient(String base, Supplier<String> token) {
        this.base = base;
        this.token = token;
    }

    /**
     * @param id product id
     * @return the product
     */
    public Product getProduct(UUID id) throws Exception {
        HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/v1/products/" + id)).GET());
        JsonNode b = body(r, 200);
        return new Product(UUID.fromString(b.get("id").asText()), b.get("sku").asText(),
                new BigDecimal(b.at("/price/amount").asText()), b.at("/price/currency").asText(),
                b.get("stockQuantity").asInt(), r.headers().firstValue("ETag").orElse(null));
    }

    /**
     * @param idempotencyKey one per business operation, reused on retries
     * @param productId      product
     * @param quantity       units
     * @return the placed order
     */
    public Order placeOrder(UUID idempotencyKey, UUID productId, int quantity) throws Exception {
        String body = """
                {"externalReference":"ERP-4711","shippingAddress":{"recipient":"Acme Stores","line1":"1 Main Road",
                 "city":"Pune","postalCode":"411001","country":"IN"},"items":[{"productId":"%s","quantity":%d}]}"""
                .formatted(productId, quantity);
        HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/v1/orders"))
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", idempotencyKey.toString())
                .POST(HttpRequest.BodyPublishers.ofString(body)));
        JsonNode b = body(r, 201);
        return new Order(UUID.fromString(b.get("id").asText()), b.get("status").asText(),
                new BigDecimal(b.at("/total/amount").asText()), r.headers().firstValue("Location").orElseThrow());
    }

    /**
     * @param id order id
     * @return the order
     */
    public Order getOrder(UUID id) throws Exception {
        HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/v1/orders/" + id)).GET());
        JsonNode b = body(r, 200);
        return new Order(UUID.fromString(b.get("id").asText()), b.get("status").asText(),
                new BigDecimal(b.at("/total/amount").asText()), null);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        String t = token.get();
        if (t != null) {
            request.header("Authorization", "Bearer " + t);
        }
        return http.send(request.header("Accept", "application/json").build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode body(HttpResponse<String> r, int expected) throws Exception {
        if (r.statusCode() != expected) {
            JsonNode problem = r.body().isEmpty() ? json.createObjectNode() : json.readTree(r.body());
            throw new ApiProblem(r.statusCode(), problem.path("errorCode").asText(null));
        }
        return json.readTree(r.body());
    }
}
