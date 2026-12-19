package com.example.partnerapi.contract.pact;

import au.com.dius.pact.provider.junit5.HttpTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.State;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import com.example.partnerapi.api.dto.order.CreateOrderRequest;
import com.example.partnerapi.api.dto.order.PostalAddress;
import com.example.partnerapi.domain.ProductStatus;
import com.example.partnerapi.web.ETags;
import com.example.partnerapi.repository.ProductRepository;
import com.example.partnerapi.service.OrderService;
import com.example.partnerapi.support.TestTokens;
import org.apache.hc.core5.http.HttpRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>Provider side</b>: replays every interaction in every consumer pact against the running
 * API (real Tomcat, real security, real database) and checks each response against what that
 * consumer recorded. It fails if a change would break an actual partner integration, even a
 * change the OpenAPI diff considers compatible (e.g. a field a consumer depends on becoming
 * {@code null} in practice).
 *
 * <p>Pacts are read from {@code src/test/resources/pacts}, which stands in for a Pact Broker.
 * Provider states set up the data each interaction assumes. The consumer's placeholder token is
 * swapped for a real signed one, so authentication runs for real.
 */
@Provider("partner-api")
@PactFolder("src/test/resources/pacts")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestTokens.class)
class PartnerApiProviderPactTest {

    static final UUID PRODUCT = UUID.fromString("0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03");

    @LocalServerPort int port;
    @Autowired ProductRepository products;
    @Autowired OrderService orders;
    @Autowired TransactionTemplate tx;

    @BeforeEach
    void target(PactVerificationContext context) {
        context.setTarget(new HttpTestTarget("localhost", port));
    }

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void verify(PactVerificationContext context, HttpRequest request) {
        if (request.containsHeader("Authorization")) {
            request.setHeader("Authorization", "Bearer " + TestTokens.partner(TestTokens.ACME,
                    "products.read products.write orders.read orders.write"));
        }
        context.verifyInteraction();
    }

    @State("partner-acme owns active product 0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03 with stock")
    void productWithStock() {
        stock(50);
    }

    @State("partner-acme owns active product 0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03 with 1 in stock")
    void productWithOneInStock() {
        stock(1);
    }

    @State("partner-acme owns active product 0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03 with stock, ETag known")
    Map<String, Object> productWithKnownEtag() {
        stock(50);
        long version = products.findByPublicIdAndOwnerId(PRODUCT, TestTokens.ACME).orElseThrow().getVersion();
        return Map.of("etag", ETags.of(version));               // injected into the If-Match header
    }

    @State("partner-acme has a placed order")
    Map<String, Object> placedOrder() {
        stock(50);
        UUID id = orders.place(TestTokens.ACME, new CreateOrderRequest("PACT-STATE",
                new PostalAddress("A", "B", null, "C", "560001", "IN"),
                List.of(new CreateOrderRequest.Line(PRODUCT, 1)))).body().id();
        return Map.of("orderId", id.toString());                // injected into the request path
    }

    private void stock(int quantity) {
        tx.executeWithoutResult(s -> {
            var p = products.findByPublicIdAndOwnerId(PRODUCT, TestTokens.ACME).orElseThrow();
            p.setStockQuantity(quantity);
            p.setStatus(ProductStatus.ACTIVE);
        });
    }
}
