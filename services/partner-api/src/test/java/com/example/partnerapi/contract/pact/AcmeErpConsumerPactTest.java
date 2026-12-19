package com.example.partnerapi.contract.pact;

import au.com.dius.pact.consumer.MockServer;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.math.BigDecimal;
import java.util.UUID;

import static au.com.dius.pact.consumer.dsl.LambdaDsl.newJsonBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * <b>Consumer side</b> (normally in the partner's repository): runs {@link AcmeErpClient}
 * against a Pact mock server and records each interaction it relies on in
 * {@code target/pacts/acme-erp-partner-api.json}. That file is then published (here: copied to
 * {@code src/test/resources/pacts}) and verified against the real API by
 * {@code PartnerApiProviderPactTest}.
 *
 * <p>Matchers ({@code uuid}, {@code stringType}, {@code stringMatcher}…) record the <i>shape</i>
 * the client needs, not example values, so the provider stays free to return any valid data.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "partner-api", pactVersion = PactSpecVersion.V3)
class AcmeErpConsumerPactTest {

    static final String PRODUCT = "0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03";
    static final String UUID_RE = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    static final String ADDRESS = """
            {"externalReference":"ERP-4711","shippingAddress":{"recipient":"Acme Stores","line1":"1 Main Road",
             "city":"Pune","postalCode":"411001","country":"IN"},"items":[{"productId":"%s","quantity":%d}]}""";

    @Pact(consumer = "acme-erp")
    RequestResponsePact readProduct(PactDslWithProvider builder) {
        return builder
                .given("partner-acme owns active product " + PRODUCT + " with stock")
                .uponReceiving("a request for one product")
                    .method("GET").path("/v1/products/" + PRODUCT)
                    .matchHeader("Authorization", "Bearer .+", "Bearer token")
                .willRespondWith()
                    .status(200)
                    .matchHeader("ETag", "\"\\d+\"", "\"0\"")
                    .body(newJsonBody(b -> {
                        b.stringValue("id", PRODUCT);
                        b.stringType("sku", "BK-DDD-01");
                        b.object("price", p -> {
                            p.stringMatcher("amount", "\\d+\\.\\d{2}", "3499.00");      // money is a string
                            p.stringMatcher("currency", "[A-Z]{3}", "INR");
                        });
                        b.integerType("stockQuantity", 50);
                    }).build())
                .toPact();
    }

    @Pact(consumer = "acme-erp")
    RequestResponsePact placeOrder(PactDslWithProvider builder) {
        return builder
                .given("partner-acme owns active product " + PRODUCT + " with stock")
                .uponReceiving("an order for one unit")
                    .method("POST").path("/v1/orders")
                    .matchHeader("Authorization", "Bearer .+", "Bearer token")
                    .matchHeader("Idempotency-Key", UUID_RE, "6a1f0c2e-1111-4a2b-9c3d-00000000a001")
                    .matchHeader("Content-Type", "application/json.*", "application/json")
                    .body(ADDRESS.formatted(PRODUCT, 1), "application/json")
                .willRespondWith()
                    .status(201)
                    .matchHeader("Location", ".*/v1/orders/" + UUID_RE, "http://localhost/v1/orders/5c1e2f3a-0000-4000-8000-000000000001")
                    .body(newJsonBody(b -> {
                        b.uuid("id");
                        b.stringValue("status", "PLACED");
                        b.object("total", t -> t.stringMatcher("amount", "\\d+\\.\\d{2}", "3499.00"));
                    }).build())
                .toPact();
    }

    @Pact(consumer = "acme-erp")
    RequestResponsePact orderBeyondStock(PactDslWithProvider builder) {
        return builder
                .given("partner-acme owns active product " + PRODUCT + " with 1 in stock")
                .uponReceiving("an order for more than the stock")
                    .method("POST").path("/v1/orders")
                    .matchHeader("Authorization", "Bearer .+", "Bearer token")
                    .matchHeader("Idempotency-Key", UUID_RE, "6a1f0c2e-1111-4a2b-9c3d-00000000a002")
                    .matchHeader("Content-Type", "application/json.*", "application/json")
                    .body(ADDRESS.formatted(PRODUCT, 5), "application/json")
                .willRespondWith()
                    .status(422)
                    .matchHeader("Content-Type", "application/problem\\+json.*", "application/problem+json")
                    .body(newJsonBody(b -> b.stringValue("errorCode", "ORD-422-001")).build())
                .toPact();
    }

    @Pact(consumer = "acme-erp")
    RequestResponsePact readOrder(PactDslWithProvider builder) {
        return builder
                .given("partner-acme has a placed order")
                .uponReceiving("a request for one order")
                    .method("GET")
                    .pathFromProviderState("/v1/orders/${orderId}", "/v1/orders/5c1e2f3a-0000-4000-8000-000000000001")
                    .matchHeader("Authorization", "Bearer .+", "Bearer token")
                .willRespondWith()
                    .status(200)
                    .body(newJsonBody(b -> {
                        b.uuid("id");
                        b.stringMatcher("status", "PLACED|SHIPPED|DELIVERED|CANCELLED", "PLACED");
                        b.object("total", t -> t.stringMatcher("amount", "\\d+\\.\\d{2}", "3499.00"));
                    }).build())
                .toPact();
    }

    @Pact(consumer = "acme-erp")
    RequestResponsePact noToken(PactDslWithProvider builder) {
        return builder
                .uponReceiving("a request without a token")
                    .method("GET").path("/v1/products/" + PRODUCT)
                .willRespondWith()
                    .status(401)
                    .matchHeader("WWW-Authenticate", "Bearer.*", "Bearer realm=\"partner-api\"")
                .toPact();
    }

    private static AcmeErpClient client(MockServer server) {
        return new AcmeErpClient(server.getUrl(), () -> "token");
    }

    @Test
    @PactTestFor(pactMethod = "readProduct")
    void readsAProduct(MockServer server) throws Exception {
        AcmeErpClient.Product p = client(server).getProduct(UUID.fromString(PRODUCT));
        assertThat(p.price()).isEqualByComparingTo("3499.00");
        assertThat(p.etag()).isEqualTo("\"0\"");
    }

    @Test
    @PactTestFor(pactMethod = "placeOrder")
    void placesAnOrder(MockServer server) throws Exception {
        AcmeErpClient.Order o = client(server).placeOrder(UUID.fromString("6a1f0c2e-1111-4a2b-9c3d-00000000a001"),
                UUID.fromString(PRODUCT), 1);
        assertThat(o.status()).isEqualTo("PLACED");
        assertThat(o.total()).isEqualByComparingTo(new BigDecimal("3499.00"));
        assertThat(o.location()).contains("/v1/orders/");
    }

    @Test
    @PactTestFor(pactMethod = "orderBeyondStock")
    void handlesInsufficientStock(MockServer server) {
        assertThatThrownBy(() -> client(server).placeOrder(UUID.fromString("6a1f0c2e-1111-4a2b-9c3d-00000000a002"),
                UUID.fromString(PRODUCT), 5))
                .isInstanceOfSatisfying(AcmeErpClient.ApiProblem.class, e -> assertThat(e.errorCode()).isEqualTo("ORD-422-001"));
    }

    @Test
    @PactTestFor(pactMethod = "readOrder")
    void readsAnOrder(MockServer server) throws Exception {
        assertThat(client(server).getOrder(UUID.fromString("5c1e2f3a-0000-4000-8000-000000000001")).status()).isEqualTo("PLACED");
    }

    @Test
    @PactTestFor(pactMethod = "noToken")
    void surfaces401(MockServer server) {
        assertThatThrownBy(() -> new AcmeErpClient(server.getUrl(), () -> null).getProduct(UUID.fromString(PRODUCT)))
                .isInstanceOfSatisfying(AcmeErpClient.ApiProblem.class, e -> assertThat(e.status()).isEqualTo(401));
    }
}
