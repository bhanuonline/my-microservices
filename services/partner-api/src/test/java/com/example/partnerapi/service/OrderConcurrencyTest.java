package com.example.partnerapi.service;

import com.example.partnerapi.api.dto.order.CreateOrderRequest;
import com.example.partnerapi.api.dto.order.PostalAddress;
import com.example.partnerapi.domain.Product;
import com.example.partnerapi.domain.ProductStatus;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.FieldRuleViolationException;
import com.example.partnerapi.error.Exceptions.RetryableConflictException;
import com.example.partnerapi.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Concurrency guarantees that HTTP-level tests cannot reach deterministically.
 */
@SpringBootTest
class OrderConcurrencyTest {

    private static final String PARTNER = "partner-acme";

    @Autowired OrderService orders;
    @Autowired IdempotencyService idempotency;
    @Autowired ProductRepository products;

    private UUID product(int stock) {
        Product p = new Product();
        p.assignOwner(PARTNER);
        p.setSku("C-" + UUID.randomUUID().toString().substring(0, 8));
        p.setName("Contended");
        p.setCategory("TOOLS");
        p.setPriceAmount(new BigDecimal("1.00"));
        p.setPriceCurrency("INR");
        p.setStockQuantity(stock);
        p.setStatus(ProductStatus.ACTIVE);
        return products.saveAndFlush(p).getPublicId();
    }

    private static CreateOrderRequest order(UUID productId) {
        return new CreateOrderRequest(null,
                new PostalAddress("A", "B", null, "C", "560001", "IN"),
                List.of(new CreateOrderRequest.Line(productId, 1)));
    }

    @Test
    void concurrentOrdersNeverOversell() throws Exception {
        UUID id = product(3);
        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Callable<String> task = () -> {
                start.await();
                try {
                    orders.place(PARTNER, order(id));
                    return "OK";
                } catch (FieldRuleViolationException e) {
                    return e.getErrorCode().name();
                }
            };
            results.add(pool.submit(task));
        }
        start.countDown();
        List<String> outcomes = new ArrayList<>();
        for (Future<String> f : results) {
            outcomes.add(f.get());
        }
        pool.shutdown();

        assertThat(outcomes).filteredOn("OK"::equals).hasSize(3);
        // Losers see either "not enough stock" or, once the last unit went, "not orderable".
        assertThat(outcomes).filteredOn(o -> !o.equals("OK"))
                .allMatch(o -> o.equals("INSUFFICIENT_STOCK") || o.equals("PRODUCT_NOT_ORDERABLE"));
        Product after = products.findByPublicIdAndOwnerId(id, PARTNER).orElseThrow();
        assertThat(after.getStockQuantity()).isZero();
        assertThat(after.getStatus()).isEqualTo(ProductStatus.OUT_OF_STOCK);
    }

    @Test
    void duplicateWhileFirstIsRunningGets409() {
        String key = UUID.randomUUID().toString();
        CreateOrderRequest body = order(product(5));
        // The "first request" is still inside its action when the duplicate arrives.
        assertThatThrownBy(() -> idempotency.execute(PARTNER, key, "test", body, String.class, () ->
                idempotency.execute(PARTNER, key, "test", body, String.class, () -> ResponseEntity.ok("inner"))))
                .isInstanceOfSatisfying(RetryableConflictException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_IN_PROGRESS);
                    assertThat(e.getRetryAfterSeconds()).isBetween(1, 5);
                });
        // The failed outer call released the key: it is usable again.
        ResponseEntity<String> r = idempotency.execute(PARTNER, key, "test", body, String.class, () -> ResponseEntity.ok("fresh"));
        assertThat(r.getBody()).isEqualTo("fresh");
    }
}
