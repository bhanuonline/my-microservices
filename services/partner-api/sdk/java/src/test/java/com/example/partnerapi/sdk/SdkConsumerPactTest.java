package com.example.partnerapi.sdk;

import au.com.dius.pact.consumer.MockServer;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.example.partnerapi.sdk.Products.ProductFilter;
import com.example.partnerapi.sdk.v1.model.CreateOrderRequest;
import com.example.partnerapi.sdk.v1.model.OrderLineRequest;
import com.example.partnerapi.sdk.v1.model.PostalAddress;
import com.example.partnerapi.sdk.v2.model.Product;
import com.example.partnerapi.sdk.v2.model.ProductPatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.UUID;

import static au.com.dius.pact.consumer.dsl.LambdaDsl.newJsonBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * <b>Consumer side</b> of the SDK's contract: records what the SDK sends and relies on, by
 * driving the real SDK against Pact's mock server. The resulting
 * {@code target/pacts/partner-api-java-sdk-partner-api.json} is copied into the service's
 * {@code src/test/resources/pacts}, where {@code PartnerApiProviderPactTest} replays it against
 * the running API. A server change that would break the SDK then fails the service's build.
 * <p>
 * Matchers check shapes and formats, not values (ids, ETags, timestamps differ per run). Ids
 * and the ETag the provider must accept come from provider states.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "partner-api", pactVersion = PactSpecVersion.V3)
class SdkConsumerPactTest {

    static final String PRODUCT = "0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03";
    static final String WITH_STOCK = "partner-acme owns active product " + PRODUCT + " with stock";
    static final String TOKEN = "Bearer .+";
    static final String UUID_RE = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    static PartnerApi sdk(MockServer server) {
        return PartnerApi.builder().baseUrl(server.getUrl()).tokenProvider(TokenProvider.of("token"))
                .retry(RetryPolicy.NONE).onDeprecation(n -> { }).build();
    }

    // ------------------------------------------------------------------ v2 products

    @Pact(consumer = "partner-api-java-sdk")
    RequestResponsePact getProductV2(PactDslWithProvider builder) {
        return builder
                .given(WITH_STOCK)
                .uponReceiving("SDK: get a v2 product")
                    .method("GET").path("/v2/products/" + PRODUCT)
                    .matchHeader("Authorization", TOKEN, "Bearer token")
                    .matchHeader("X-Request-Id", ".+", "8c0e1a52-0f7a-4d5e-a3c2-3a8b7a0f9e11")
                .willRespondWith()
                    .status(200)
                    .matchHeader("ETag", "\"\\d+\"", "\"3\"")
                    .body(newJsonBody(b -> {
                        b.stringValue("id", PRODUCT);
                        b.stringType("sku", "BK-DDD-01");
                        b.stringType("name", "Domain-Driven Design");
                        b.object("price", p -> {
                            p.integerType("amountMinor", 349900);                  // v2 money: integer minor units
                            p.stringMatcher("currency", "[A-Z]{3}", "INR");
                        });
                        b.integerType("stockQuantity", 50);
                        b.stringMatcher("status", "DRAFT|ACTIVE|OUT_OF_STOCK|DISCONTINUED", "ACTIVE");
                    }).build())
                .toPact();
    }

    @Test
    @PactTestFor(pactMethod = "getProductV2")
    void getProductV2(MockServer server) {
        Versioned<Product> p = sdk(server).products().get(UUID.fromString(PRODUCT));
        assertThat(p.etag()).matches("\"\\d+\"");
        assertThat(p.value().getPrice().getAmountMinor()).isEqualTo(349900L);
        assertThat(p.value().getStatus()).isEqualTo(Product.StatusEnum.ACTIVE);
    }

    @Pact(consumer = "partner-api-java-sdk")
    RequestResponsePact patchProductV2(PactDslWithProvider builder) {
        return builder
                .given("partner-acme owns active product " + PRODUCT + " with stock, ETag known")
                .uponReceiving("SDK: merge-patch a v2 product with If-Match")
                    .method("PATCH").path("/v2/products/" + PRODUCT)
                    .matchHeader("Authorization", TOKEN, "Bearer token")
                    .matchHeader("Content-Type", "application/merge-patch\\+json.*", "application/merge-patch+json")
                    .headerFromProviderState("If-Match", "${etag}", "\"3\"")
                    .body("{\"stockQuantity\":7}")
                .willRespondWith()
                    .status(200)
                    .matchHeader("ETag", "\"\\d+\"", "\"4\"")
                    .body(newJsonBody(b -> {
                        b.stringValue("id", PRODUCT);
                        b.integerType("stockQuantity", 7);
                    }).build())
                .toPact();
    }

    @Test
    @PactTestFor(pactMethod = "patchProductV2")
    void patchProductV2(MockServer server) {
        var updated = sdk(server).products().update(UUID.fromString(PRODUCT), "\"3\"", new ProductPatch().stockQuantity(7));
        assertThat(updated.value().getStockQuantity()).isEqualTo(7);
        assertThat(updated.etag()).isEqualTo("\"4\"");
    }

    @Pact(consumer = "partner-api-java-sdk")
    RequestResponsePact listProductsV2(PactDslWithProvider builder) {
        return builder
                .given(WITH_STOCK)
                .uponReceiving("SDK: list active v2 products, one page")
                    .method("GET").path("/v2/products")
                    .query("limit=100&status=ACTIVE")
                    .matchHeader("Authorization", TOKEN, "Bearer token")
                .willRespondWith()
                    .status(200)
                    .body(newJsonBody(b -> {
                        b.minArrayLike("data", 1, item -> {
                            item.uuid("id");
                            item.object("price", p -> p.integerType("amountMinor", 349900));
                            item.stringValue("status", "ACTIVE");
                        });
                        b.object("page", p -> p.integerType("limit", 100));
                    }).build())
                .toPact();
    }

    @Test
    @PactTestFor(pactMethod = "listProductsV2")
    void listProductsV2(MockServer server) {
        List<Product> all = sdk(server).products().list(ProductFilter.all().status("ACTIVE")).toList();
        assertThat(all).isNotEmpty().allMatch(p -> p.getStatus() == Product.StatusEnum.ACTIVE);
    }

    @Pact(consumer = "partner-api-java-sdk")
    RequestResponsePact productNotFound(PactDslWithProvider builder) {
        return builder
                .uponReceiving("SDK: get a product that does not exist")
                    .method("GET").path("/v2/products/00000000-0000-4000-8000-000000000000")
                    .matchHeader("Authorization", TOKEN, "Bearer token")
                .willRespondWith()
                    .status(404)
                    .matchHeader("Content-Type", "application/problem\\+json.*", "application/problem+json")
                    .body(newJsonBody(b -> {
                        b.integerType("status", 404);
                        b.stringValue("errorCode", "PRD-404-001");
                        b.stringType("title", "Product not found");
                        b.stringType("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
                    }).build())
                .toPact();
    }

    @Test
    @PactTestFor(pactMethod = "productNotFound")
    void productNotFound(MockServer server) {
        assertThatThrownBy(() -> sdk(server).products().get(UUID.fromString("00000000-0000-4000-8000-000000000000")))
                .isInstanceOfSatisfying(ProblemException.class, e -> {
                    assertThat(e.is("PRD-404-001")).isTrue();
                    assertThat(e.traceId()).isNotBlank();
                });
    }

    // ------------------------------------------------------------------ v1 orders

    @Pact(consumer = "partner-api-java-sdk")
    RequestResponsePact placeOrder(PactDslWithProvider builder) {
        return builder
                .given(WITH_STOCK)
                .uponReceiving("SDK: place an order with a generated Idempotency-Key")
                    .method("POST").path("/v1/orders")
                    .matchHeader("Authorization", TOKEN, "Bearer token")
                    .matchHeader("Idempotency-Key", UUID_RE, "6a1f3c9e-2b4d-4e8f-9a0b-1c2d3e4f5a6b")
                    .matchHeader("Content-Type", "application/json.*", "application/json")
                    .body(newJsonBody(b -> {
                        b.stringValue("externalReference", "SDK-PACT-1");
                        b.object("shippingAddress", a -> {
                            a.stringValue("recipient", "Asha Rao");
                            a.stringValue("line1", "12 MG Road");
                            a.stringValue("city", "Bengaluru");
                            a.stringValue("postalCode", "560001");
                            a.stringValue("country", "IN");
                        });
                        b.array("items", items -> items.object(i -> {
                            i.stringValue("productId", PRODUCT);
                            i.numberValue("quantity", 1);
                        }));
                    }).build())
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

    @Test
    @PactTestFor(pactMethod = "placeOrder")
    void placeOrder(MockServer server) {
        var order = sdk(server).orders().place(new CreateOrderRequest().externalReference("SDK-PACT-1")
                .shippingAddress(new PostalAddress().recipient("Asha Rao").line1("12 MG Road").city("Bengaluru")
                        .postalCode("560001").country("IN"))
                .items(List.of(new OrderLineRequest().productId(UUID.fromString(PRODUCT)).quantity(1))));
        assertThat(order.value().getId()).isNotNull();
        assertThat(order.value().getStatus()).hasToString("PLACED");
    }
}
