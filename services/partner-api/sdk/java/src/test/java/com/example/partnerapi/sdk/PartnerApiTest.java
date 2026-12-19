package com.example.partnerapi.sdk;

import com.example.partnerapi.sdk.Products.ProductFilter;
import com.example.partnerapi.sdk.v1.model.CreateOrderRequest;
import com.example.partnerapi.sdk.v1.model.OrderLineRequest;
import com.example.partnerapi.sdk.v1.model.PostalAddress;
import com.example.partnerapi.sdk.v2.model.CreateProductRequest;
import com.example.partnerapi.sdk.v2.model.MoneyPatch;
import com.example.partnerapi.sdk.v2.model.Product;
import com.example.partnerapi.sdk.v2.model.ProductPatch;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PartnerApiTest {

    static final UUID ID = UUID.fromString("0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03");
    static final String PRODUCT = """
            {"id":"%s","sku":"BK-1","name":"Book","price":{"amountMinor":349900,"currency":"INR"},
             "stockQuantity":5,"status":"ACTIVE","category":"BOOKS"}""".formatted(ID);
    static final ObjectMapper JSON = new ObjectMapper();

    StubServer stub;
    List<Duration> sleeps = new ArrayList<>();
    List<DeprecationNotice> notices = new ArrayList<>();
    AtomicInteger tokenFetches = new AtomicInteger();
    PartnerApi sdk;

    @BeforeEach
    void start() throws Exception {
        stub = new StubServer();
        sdk = PartnerApi.builder().baseUrl(stub.url() + "/")
                .tokenProvider(new TokenProvider() {
                    String token;

                    @Override
                    public synchronized String token() {
                        if (token == null) {
                            token = "t" + tokenFetches.incrementAndGet();
                        }
                        return token;
                    }

                    @Override
                    public synchronized void invalidate() {
                        token = null;
                    }
                })
                .onDeprecation(notices::add)
                .sleeper(sleeps::add)
                .build();
    }

    @AfterEach
    void stop() {
        stub.close();
    }

    @Test
    void getReturnsTheProductItsEtagAndSendsAuthAgentAndRequestId() {
        stub.reply(200, PRODUCT, "ETag", "\"4\"");

        Versioned<Product> p = sdk.products().get(ID);

        assertThat(p.etag()).isEqualTo("\"4\"");
        assertThat(p.value().getPrice().getAmountMinor()).isEqualTo(349900L);
        var r = stub.requests.get(0);
        assertThat(r.path()).isEqualTo("/v2/products/" + ID);
        assertThat(r.header("Authorization")).isEqualTo("Bearer t1");
        assertThat(r.header("User-Agent")).startsWith("partner-api-java-sdk/");
        assertThat(r.header("X-Request-Id")).isNotBlank();
    }

    @Test
    void problemBecomesATypedException() {
        stub.reply(422, """
                {"type":"https://x/validation","title":"Validation failed","status":422,"errorCode":"GEN-422-001",
                 "detail":"1 field is invalid","traceId":"abc123","errors":[{"field":"price.amountMinor","message":"must be >= 0"}]}""");

        assertThatThrownBy(() -> sdk.products().create(new CreateProductRequest()))
                .isInstanceOfSatisfying(ProblemException.class, e -> {
                    assertThat(e.status()).isEqualTo(422);
                    assertThat(e.is("GEN-422-001")).isTrue();
                    assertThat(e.traceId()).isEqualTo("abc123");
                    assertThat(e.errors()).containsExactly(new ProblemException.FieldError("price.amountMinor", "must be >= 0"));
                    assertThat(e.getMessage()).contains("traceId abc123");
                });
    }

    @Test
    void readsAreRetriedHonouringRetryAfterWithOneRequestId() {
        stub.reply(503, "{\"errorCode\":\"GEN-503-001\"}", "Retry-After", "2")
            .reply(429, "{\"errorCode\":\"GEN-429-001\"}", "Retry-After", "1")
            .reply(200, PRODUCT, "ETag", "\"4\"");

        assertThat(sdk.products().get(ID).etag()).isEqualTo("\"4\"");

        assertThat(sleeps).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(1));
        assertThat(stub.requests).extracting(r -> r.header("X-Request-Id")).hasSize(3).containsOnly(stub.requests.get(0).header("X-Request-Id"));
    }

    @Test
    void retriesStopAtMaxAttemptsAndSurfaceTheProblem() {
        stub.reply(503, "{\"errorCode\":\"GEN-503-001\"}").reply(503, "{\"errorCode\":\"GEN-503-001\"}")
            .reply(503, "{\"errorCode\":\"GEN-503-001\"}", "Retry-After", "7");

        assertThatThrownBy(() -> sdk.products().get(ID))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.retryAfter()).contains(Duration.ofSeconds(7)));
        assertThat(stub.requests).hasSize(3);
    }

    @Test
    void aPlainPostIsNeverRetried() {
        stub.reply(503, "{\"errorCode\":\"GEN-503-001\"}").reply(201, PRODUCT);

        assertThatThrownBy(() -> sdk.products().create(new CreateProductRequest())).isInstanceOf(ProblemException.class);
        assertThat(stub.requests).hasSize(1);                     // could have created twice
    }

    @Test
    void placeOrderReusesItsIdempotencyKeyAcrossRetries() {
        stub.reply(502, null).reply(201, "{\"id\":\"5c1e2f3a-0000-4000-8000-000000000001\",\"status\":\"PLACED\"}", "ETag", "\"0\"");

        var order = sdk.orders().place(new CreateOrderRequest().externalReference("PO-1")
                .shippingAddress(new PostalAddress().recipient("A").line1("B").city("C").postalCode("560001").country("IN"))
                .items(List.of(new OrderLineRequest().productId(ID).quantity(1))));

        assertThat(order.etag()).isEqualTo("\"0\"");
        assertThat(stub.requests).hasSize(2);
        String key = stub.requests.get(0).header("Idempotency-Key");
        assertThat(key).isNotBlank().isEqualTo(stub.requests.get(1).header("Idempotency-Key"));
    }

    @Test
    void a401FetchesANewTokenOnce() {
        stub.reply(401, "{\"errorCode\":\"AUTH-401-001\"}").reply(200, PRODUCT, "ETag", "\"4\"");

        sdk.products().get(ID);

        assertThat(stub.requests).extracting(r -> r.header("Authorization")).containsExactly("Bearer t1", "Bearer t2");
    }

    @Test
    void aSecond401IsReturnedNotLooped() {
        stub.reply(401, "{\"errorCode\":\"AUTH-401-001\"}").reply(401, "{\"errorCode\":\"AUTH-401-001\"}");

        assertThatThrownBy(() -> sdk.products().get(ID))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.is("AUTH-401-001")).isTrue());
        assertThat(stub.requests).hasSize(2);
    }

    @Test
    void mergePatchSendsOnlyWhatWasSetAndAnExplicitNullToClear() throws Exception {
        stub.reply(200, PRODUCT, "ETag", "\"5\"");

        var updated = sdk.products().update(ID, "\"4\"", new ProductPatch()
                .price(new MoneyPatch().amountMinor(119900L))
                .description(null));

        assertThat(updated.etag()).isEqualTo("\"5\"");
        var r = stub.requests.get(0);
        assertThat(r.method()).isEqualTo("PATCH");
        assertThat(r.header("Content-Type")).startsWith("application/merge-patch+json");
        assertThat(r.header("If-Match")).isEqualTo("\"4\"");
        JsonNode body = JSON.readTree(r.body());
        assertThat(body).isEqualTo(JSON.readTree("{\"price\":{\"amountMinor\":119900},\"description\":null}"));
    }

    @Test
    void conditionalPatchIsRetriedBecauseA412MakesItSafe() {
        stub.reply(503, null).reply(200, PRODUCT, "ETag", "\"5\"");

        sdk.products().update(ID, "\"4\"", new ProductPatch().stockQuantity(3));

        assertThat(stub.requests).hasSize(2);
    }

    @Test
    void getIfChangedIsEmptyOn304() {
        stub.reply(304, null, "ETag", "\"4\"").reply(200, PRODUCT, "ETag", "\"5\"");

        assertThat(sdk.products().getIfChanged(ID, "\"4\"")).isEmpty();
        assertThat(stub.requests.get(0).header("If-None-Match")).isEqualTo("\"4\"");
        assertThat(sdk.products().getIfChanged(ID, "\"4\"")).get().extracting(Versioned::etag).isEqualTo("\"5\"");
    }

    @Test
    void listStreamsAcrossPagesLazily() {
        String p2 = PRODUCT.replace("BK-1", "BK-2");
        stub.reply(200, "{\"data\":[" + PRODUCT + "],\"page\":{\"limit\":1,\"hasMore\":true,\"nextCursor\":\"c2\"}}")
            .reply(200, "{\"data\":[" + p2 + "],\"page\":{\"limit\":1,\"hasMore\":false}}");

        var stream = sdk.products().list(ProductFilter.all().status("ACTIVE").pageSize(1));
        assertThat(stub.requests).isEmpty();                       // nothing fetched until consumed

        assertThat(stream.map(Product::getSku).toList()).containsExactly("BK-1", "BK-2");
        assertThat(stub.requests.get(0).query()).contains("limit=1").contains("status=ACTIVE").doesNotContain("cursor");
        assertThat(stub.requests.get(1).query()).contains("cursor=c2");
    }

    @Test
    void deprecationIsAnnouncedOncePerEndpoint() {
        String headers = "@1797552000";
        for (int i = 0; i < 2; i++) {
            stub.reply(200, "{\"id\":\"5c1e2f3a-0000-4000-8000-00000000000" + i + "\",\"status\":\"PLACED\"}",
                    "Deprecation", headers, "Sunset", "Wed, 30 Jun 2027 00:00:00 GMT",
                    "Link", "<https://developer.example.com/migrations/products-v2>; rel=\"deprecation\"");
        }

        sdk.orders().get(UUID.randomUUID());
        sdk.orders().get(UUID.randomUUID());

        assertThat(notices).containsExactly(new DeprecationNotice("GET", "/v1/orders/{id}", headers,
                "Wed, 30 Jun 2027 00:00:00 GMT", "https://developer.example.com/migrations/products-v2"));
    }

    @Test
    void safeToRepeatRules() {
        var base = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://x/"));
        assertThat(SdkHttpClient.safeToRepeat(base.copy().GET().build())).isTrue();
        assertThat(SdkHttpClient.safeToRepeat(base.copy().DELETE().build())).isTrue();
        assertThat(SdkHttpClient.safeToRepeat(base.copy().POST(noBody()).build())).isFalse();
        assertThat(SdkHttpClient.safeToRepeat(base.copy().header("Idempotency-Key", "k").POST(noBody()).build())).isTrue();
        assertThat(SdkHttpClient.safeToRepeat(base.copy().method("PATCH", noBody()).build())).isFalse();
        assertThat(SdkHttpClient.safeToRepeat(base.copy().header("If-Match", "\"1\"").method("PATCH", noBody()).build())).isTrue();
    }

    @Test
    void backoffWithoutRetryAfterIsJitteredAndCapped() {
        var c = new SdkHttpClient(null, null, new RetryPolicy(5, Duration.ofMillis(100), Duration.ofMillis(300)), null, d -> { });
        for (int attempt = 1; attempt <= 4; attempt++) {
            Duration d = c.backoff(attempt, java.util.Optional.empty());
            assertThat(d).isBetween(Duration.ZERO, Duration.ofMillis(Math.min(300, 100L << (attempt - 1))));
        }
        assertThat(c.backoff(1, java.util.Optional.of("3600"))).isEqualTo(Duration.ofMillis(300));   // server capped
    }

    @Test
    void builderRequiresBaseUrlAndCredentials() {
        assertThatThrownBy(() -> PartnerApi.builder().tokenProvider(TokenProvider.of("x")).build()).hasMessageContaining("baseUrl");
        assertThatThrownBy(() -> PartnerApi.builder().baseUrl("http://x").build()).hasMessageContaining("token provider");
    }

    private static java.net.http.HttpRequest.BodyPublisher noBody() {
        return java.net.http.HttpRequest.BodyPublishers.noBody();
    }
}
