package com.example.kafkalab.patterns;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.web.server.ResponseStatusException;

/** Phase 7 against an in-JVM broker. */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, kraft = true)
class PatternsIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(20);

    @Autowired PriceRequestReply price;
    @Autowired ProfileTable profiles;
    @Autowired OrderingLab ordering;
    @Autowired AccountEventSourcing accounts;
    @Autowired ChoreographySaga saga;
    @Autowired KafkaListenerEndpointRegistry registry;

    @BeforeEach
    void ready() {
        for (String id : List.of("price-server", "profiles-table", "ordering", "account-projection",
                "saga-inventory", "saga-payment", "saga-order")) {
            ContainerTestUtils.waitForAssignment(registry.getListenerContainer(id), 3);
        }
    }

    // ── request-reply ───────────────────────────────────────────────────
    @Test
    void requestReplyReturnsTheServersAnswer() {
        PriceRequestReply.Quote q = price.quote("SKU-1", 3);
        assertThat(q.sku()).isEqualTo("SKU-1");
        assertThat(q.total()).isEqualByComparingTo(q.unitPrice().multiply(BigDecimal.valueOf(3)));
        assertThat(q.correlationId()).isNotBlank();
    }

    @Test
    void requestReplyTimesOutWithGatewayTimeout() {
        assertThatThrownBy(() -> price.quote("slow-SKU", 1))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT));
    }

    // ── compacted topic as a table ──────────────────────────────────────
    @Test
    void tableKeepsLatestValuePerKey_tombstoneDeletes() {
        String a = "cust-" + UUID.randomUUID();
        String b = "cust-" + UUID.randomUUID();
        profiles.put(a, "v1");
        profiles.put(a, "v2");
        profiles.put(b, "only");
        profiles.delete(b);

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(profiles.table()).containsEntry(a, "v2").doesNotContainKey(b);
        });
        ProfileTable.Inspection log = profiles.inspect();
        assertThat(log.latestState()).containsEntry(a, "v2").doesNotContainKey(b);
        assertThat(log.recordsPerKey().get(a)).isBetween(1, 2);   // 2 until the cleaner runs, then 1
        assertThat(log.tombstones()).isGreaterThanOrEqualTo(1);    // tombstones survive delete.retention.ms
    }

    // ── ordering ────────────────────────────────────────────────────────
    @Test
    void perKeyOrderHoldsWithListenerThreadProcessing() throws InterruptedException {
        OrderingLab.Result r = ordering.run(6, 40, "sync");
        assertThat(r.processed()).isEqualTo(240);
        assertThat(r.perKeyOrderViolations()).isZero();
        assertThat(r.keyToPartition().values()).hasSizeGreaterThan(1);  // keys spread over partitions
    }

    // ── event sourcing + CQRS ───────────────────────────────────────────
    @Test
    void commandsBecomeEvents_projectionCatchesUp_andCanBeRebuilt() {
        String acc = "acc-" + UUID.randomUUID();
        accounts.open(acc);
        accounts.deposit(acc, new BigDecimal("100"));
        accounts.withdraw(acc, new BigDecimal("30"));
        assertThatThrownBy(() -> accounts.withdraw(acc, new BigDecimal("500")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("insufficient funds");

        assertThat(accounts.writeModel(acc).balance()).isEqualByComparingTo("70");
        await().atMost(WAIT).untilAsserted(() -> {
            AccountEventSourcing.AccountView v = accounts.readModel(acc);
            assertThat(v).isNotNull();
            assertThat(v.balance()).isEqualByComparingTo("70");
            assertThat(v.version()).isEqualTo(3);   // rejected command → no event
        });

        accounts.rebuildProjection();
        await().atMost(WAIT).untilAsserted(() -> {
            AccountEventSourcing.AccountView v = accounts.readModel(acc);
            assertThat(v).isNotNull();
            assertThat(v.balance()).isEqualByComparingTo("70");
            assertThat(v.history()).hasSize(3);
        });
    }

    // ── choreography saga ───────────────────────────────────────────────
    @Test
    void happyPathConfirmsTheOrder() {
        String id = saga.placeOrder("SKU-1", new BigDecimal("50"));
        await().atMost(WAIT).untilAsserted(() -> {
            ChoreographySaga.View v = saga.view(id);
            assertThat(v.status()).isEqualTo("CONFIRMED");
            assertThat(v.reservation()).isEqualTo("RESERVED");
        });
    }

    @Test
    void outOfStockCancelsWithoutTouchingPayment() {
        String id = saga.placeOrder("oos-SKU", new BigDecimal("50"));
        await().atMost(WAIT).untilAsserted(() -> {
            ChoreographySaga.View v = saga.view(id);
            assertThat(v.status()).isEqualTo("CANCELLED");
            assertThat(v.timeline()).noneMatch(t -> t.startsWith("payment"));
        });
    }

    @Test
    void paymentFailureCancelsAndCompensatesTheReservation() {
        String id = saga.placeOrder("SKU-2", new BigDecimal("5000"));
        await().atMost(WAIT).untilAsserted(() -> {
            ChoreographySaga.View v = saga.view(id);
            assertThat(v.status()).isEqualTo("CANCELLED");
            assertThat(v.reservation()).isEqualTo("RELEASED");
            assertThat(v.timeline()).contains("inventory → STOCK_RESERVED", "payment → PAYMENT_FAILED",
                    "inventory → STOCK_RELEASED", "order → ORDER_CANCELLED");
        });
    }
}
