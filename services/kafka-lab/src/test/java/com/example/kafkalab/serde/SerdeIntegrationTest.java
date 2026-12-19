package com.example.kafkalab.serde;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import com.example.kafkalab.serde.event.OrderEvent;
import com.example.kafkalab.serde.event.PaymentEvent;

/** Phase 4 against an in-JVM broker: type headers, @KafkaHandler, @JsonTypeInfo, evolution, poison pills. */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, kraft = true)
class SerdeIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(15);

    @Autowired SerdeProducer producer;
    @Autowired SerdeLog log;
    @Autowired KafkaListenerEndpointRegistry registry;
    @Autowired EmbeddedKafkaBroker broker;

    @BeforeEach
    void ready() {
        ContainerTestUtils.waitForAssignment(registry.getListenerContainer("serde-orders"), 3);
        ContainerTestUtils.waitForAssignment(registry.getListenerContainer("serde-payments"), 3);
    }

    @Test
    void orderFlowIsRoutedToTheRightHandlers_inOrder() {
        String orderId = "ORD-" + UUID.randomUUID();
        List<SerdeProducer.Sent> sent = producer.orderFlow(orderId);
        assertThat(sent).extracting(SerdeProducer.Sent::partition).containsOnly(sent.get(0).partition());

        await().atMost(WAIT).untilAsserted(() -> {
            List<SerdeLog.Received> mine = log.received().stream()
                    .filter(r -> r.payload() instanceof OrderEvent e && e.orderId().equals(orderId))
                    .sorted((a, b) -> Long.compare(a.offset(), b.offset()))
                    .toList();
            assertThat(mine).extracting(SerdeLog.Received::handler)
                    .containsExactly("created", "paid", "default", "cancelled"); // shipped → default handler
            assertThat(mine.get(0).payload()).isInstanceOf(OrderEvent.OrderCreated.class);
        });
    }

    @Test
    void wireFormatIsPlainJsonPlusShortTypeIdHeader() {
        String orderId = "ORD-" + UUID.randomUUID();
        producer.orderFlow(orderId);

        Map<String, Object> props = KafkaTestUtils.consumerProps("wire-check-" + UUID.randomUUID(), "false", broker);
        try (Consumer<String, String> c = new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(),
                new StringDeserializer()).createConsumer()) {
            c.subscribe(List.of("lab.serde.orders")); // created by our NewTopic bean, not by @EmbeddedKafka
            await().atMost(WAIT).untilAsserted(() -> {
                ConsumerRecord<String, String> created = null;
                for (ConsumerRecord<String, String> r : KafkaTestUtils.getRecords(c, Duration.ofSeconds(2))) {
                    if (orderId.equals(r.key()) && "orderCreated".equals(typeId(r))) {
                        created = r;
                    }
                }
                assertThat(created).isNotNull();
                assertThat(created.value())
                        .startsWith("{\"orderId\":\"" + orderId + "\"")
                        .contains("\"amount\":149.90")
                        .doesNotContain("OrderCreated");                       // no class name in the payload
                assertThat(created.value()).containsPattern("\"occurredAt\":\"\\d{4}-\\d{2}-\\d{2}T"); // ISO-8601
            });
        }
    }

    @Test
    void paymentSubtypesComeFromTheJsonTypeProperty_evenFromARawNonSpringProducer() {
        String orderId = "ORD-" + UUID.randomUUID();
        producer.paymentFlow(orderId);
        producer.raw("payments", orderId, null,
                "{\"type\":\"FAILED\",\"paymentId\":\"PAY-RAW\",\"orderId\":\"" + orderId + "\",\"errorCode\":\"CARD_EXPIRED\"}");

        await().atMost(WAIT).untilAsserted(() -> {
            List<String> handlers = log.received().stream()
                    .filter(r -> r.payload() instanceof PaymentEvent.PaymentAuthorized a && a.orderId().equals(orderId)
                            || r.payload() instanceof PaymentEvent.PaymentFailed f && f.orderId().equals(orderId))
                    .map(SerdeLog.Received::handler).toList();
            assertThat(handlers).containsExactlyInAnyOrder("authorized", "failed", "failed");
        });
    }

    @Test
    void extraFieldIsIgnored_missingFieldBecomesNull() {
        String orderId = "ORD-" + UUID.randomUUID();
        producer.raw("orders", orderId, "orderCancelled",
                "{\"orderId\":\"" + orderId + "\",\"reason\":\"late\",\"couponCode\":\"NEW-FIELD\"}");

        await().atMost(WAIT).untilAsserted(() -> assertThat(log.received()).anySatisfy(r -> {
            assertThat(r.payload()).isInstanceOf(OrderEvent.OrderCancelled.class);
            OrderEvent.OrderCancelled c = (OrderEvent.OrderCancelled) r.payload();
            assertThat(c.orderId()).isEqualTo(orderId);
            assertThat(c.reason()).isEqualTo("late");
            assertThat(c.occurredAt()).isNull();
        }));
    }

    @Test
    void poisonPillsAreRecordedAndSkipped_consumerKeepsGoing() {
        String key = "poison-" + UUID.randomUUID();
        producer.raw("orders", key, "orderCreated", "this is { not json");
        producer.raw("orders", key, null, "{\"orderId\":\"no-type-header\"}");
        producer.raw("orders", key, "orderRefunded", "{\"orderId\":\"x\"}");
        producer.raw("payments", key, null, "{\"type\":\"REFUNDED\",\"paymentId\":\"p\"}");
        String after = "ORD-" + UUID.randomUUID();
        producer.orderFlow(after);

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(log.poisonPills())
                    .filteredOn(p -> p.rawValue() != null && (p.rawValue().contains("not json")
                            || p.rawValue().contains("no-type-header") || p.rawValue().contains("\"x\"")
                            || p.rawValue().contains("REFUNDED")))
                    .hasSize(4)
                    .allSatisfy(p -> assertThat(p.deserializationFailure()).isTrue());
            assertThat(log.received())
                    .anyMatch(r -> r.payload() instanceof OrderEvent e && e.orderId().equals(after));
        });
    }

    private static String typeId(ConsumerRecord<String, String> r) {
        var h = r.headers().lastHeader("__TypeId__");
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }
}
