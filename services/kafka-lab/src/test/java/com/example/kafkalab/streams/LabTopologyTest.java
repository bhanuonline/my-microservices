package com.example.kafkalab.streams;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.state.WindowStore;
import org.apache.kafka.streams.state.WindowStoreIterator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.kafkalab.streams.StreamsModel.Customer;
import com.example.kafkalab.streams.StreamsModel.CustomerTotals;
import com.example.kafkalab.streams.StreamsModel.EnrichedOrder;
import com.example.kafkalab.streams.StreamsModel.Order;
import com.example.kafkalab.streams.StreamsModel.PaidOrder;
import com.example.kafkalab.streams.StreamsModel.Payment;
import com.example.kafkalab.streams.StreamsModel.Product;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The topology without any broker: {@link TopologyTestDriver} runs it synchronously in this thread,
 * with record timestamps WE choose → windowing, grace, suppression and join windows are deterministic.
 */
class LabTopologyTest {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");   // aligned to a 1-min window

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private TopologyTestDriver driver;
    private TestInputTopic<String, String> orders;
    private TestInputTopic<String, String> payments;
    private TestInputTopic<String, String> customers;
    private TestInputTopic<String, String> products;

    @BeforeEach
    void setUp() throws Exception {
        StreamsBuilder builder = new StreamsBuilder();
        new LabTopology(mapper).build(builder);

        Properties props = LabTopology.commonProps();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "lab-topology-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");          // never contacted
        props.put(StreamsConfig.STATE_DIR_CONFIG, Files.createTempDirectory("ttd").toString());
        driver = new TopologyTestDriver(builder.build(), props, T0);

        StringSerializer s = new StringSerializer();
        orders = driver.createInputTopic(LabTopology.ORDERS, s, s);
        payments = driver.createInputTopic(LabTopology.PAYMENTS, s, s);
        customers = driver.createInputTopic(LabTopology.CUSTOMERS, s, s);
        products = driver.createInputTopic(LabTopology.PRODUCTS, s, s);

        customers.pipeInput("c1", json(new Customer("c1", "Asha", "GOLD")), T0);
        products.pipeInput("p-book", json(new Product("p-book", "Kafka Book", "books")), T0);
        products.pipeInput("p-tv", json(new Product("p-tv", "TV", "electronics")), T0);
    }

    @AfterEach
    void tearDown() {
        driver.close();
    }

    @Test
    void invalidOrdersAreRoutedAwayAndNeverReachDownstream() {
        order("o1", "c1", "p-book", 0, "10", T0);         // qty 0
        order("o2", "c1", "p-book", 1, "-5", T0);         // negative amount

        assertThat(output(LabTopology.ORDERS_INVALID).readKeyValuesToMap()).containsOnlyKeys("o1", "o2");
        assertThat(output(LabTopology.ORDERS_ENRICHED).isEmpty()).isTrue();
    }

    @Test
    void largeOrdersProduceAnAlert_statelessFilterAndMapValues() {
        order("o1", "c1", "p-tv", 1, "900", T0);
        order("o2", "c1", "p-book", 1, "20", T0);

        List<KeyValue<String, String>> alerts = output(LabTopology.ORDERS_LARGE).readKeyValuesToList();
        assertThat(alerts).hasSize(1);
        assertThat(alerts.get(0).key).isEqualTo("o1");
        assertThat(alerts.get(0).value).startsWith("LARGE order o1");
    }

    @Test
    void enrichmentJoinsGlobalProductAndCustomerTable_rekeyedByCustomer() throws Exception {
        order("o1", "c1", "p-book", 2, "40", T0);
        order("o2", "c-new", "p-unknown", 1, "15", T0);

        Map<String, String> out = output(LabTopology.ORDERS_ENRICHED).readKeyValuesToMap();
        EnrichedOrder known = mapper.readValue(out.get("c1"), EnrichedOrder.class);     // key is now customerId
        assertThat(known.customerName()).isEqualTo("Asha");
        assertThat(known.tier()).isEqualTo("GOLD");
        assertThat(known.category()).isEqualTo("books");
        EnrichedOrder unknown = mapper.readValue(out.get("c-new"), EnrichedOrder.class);
        assertThat(unknown.tier()).isEqualTo("UNKNOWN");                                // leftJoin keeps it
        assertThat(unknown.category()).isEqualTo("UNKNOWN");
    }

    @Test
    void tableUpdateAffectsOnlyLaterOrders() throws Exception {
        order("o1", "c1", "p-book", 1, "10", T0);
        customers.pipeInput("c1", json(new Customer("c1", "Asha", "PLATINUM")), T0.plusSeconds(1));
        order("o2", "c1", "p-book", 1, "10", T0.plusSeconds(2));

        List<String> tiers = output(LabTopology.ORDERS_ENRICHED).readValuesToList().stream()
                .map(v -> read(v, EnrichedOrder.class).tier()).toList();
        assertThat(tiers).containsExactly("GOLD", "PLATINUM");   // a KStream–KTable join is NOT retroactive
    }

    @Test
    void aggregationKeepsRunningTotalsPerCustomer_queryableStore() {
        order("o1", "c1", "p-book", 1, "40", T0);
        order("o2", "c1", "p-tv", 1, "600", T0.plusSeconds(5));

        KeyValueStore<String, CustomerTotals> store = driver.getKeyValueStore(LabTopology.CUSTOMER_TOTALS_STORE);
        CustomerTotals c1 = store.get("c1");
        assertThat(c1.orders()).isEqualTo(2);
        assertThat(c1.totalSpend()).isEqualByComparingTo("640");
        // cache disabled → one changelog record per update
        assertThat(output(LabTopology.CUSTOMER_TOTALS).readValuesToList()).hasSize(2);
    }

    @Test
    void duplicateOrderIdIsDroppedWithinTtlAndAcceptedAfterIt() {
        order("o1", "c1", "p-book", 1, "40", T0);
        order("o1", "c1", "p-book", 1, "40", T0.plusSeconds(1));                   // producer retry / resend
        KeyValueStore<String, CustomerTotals> store = driver.getKeyValueStore(LabTopology.CUSTOMER_TOTALS_STORE);
        assertThat(store.get("c1").orders()).isEqualTo(1);

        order("o1", "c1", "p-book", 1, "40", T0.plus(LabTopology.DEDUPE_TTL).plus(Duration.ofMinutes(1)));
        assertThat(store.get("c1").orders()).isEqualTo(2);
    }

    @Test
    void windowedCountIsEmittedOnlyWhenTheWindowCloses_suppress() {
        TestOutputTopic<String, String> counts = output(LabTopology.CATEGORY_COUNTS);
        order("o1", "c1", "p-book", 1, "10", T0.plusSeconds(5));
        order("o2", "c1", "p-book", 1, "10", T0.plusSeconds(20));
        order("o3", "c1", "p-tv", 1, "10", T0.plusSeconds(30));
        order("o4", "c1", "p-book", 1, "10", T0.plusSeconds(65));                   // next window; still in grace
        assertThat(counts.isEmpty()).as("window [10:00,10:01) not closed yet (grace 10 s)").isTrue();

        // Out-of-order but within grace → still counted in the first window
        order("o5", "c1", "p-tv", 1, "10", T0.plusSeconds(50));

        order("o6", "c1", "p-book", 1, "10", T0.plusSeconds(71));                   // stream time ≥ end + grace
        assertThat(counts.readKeyValuesToMap()).containsOnly(
                Map.entry("books@" + T0, "2"), Map.entry("electronics@" + T0, "2"));

        // Too late (after window end + grace) → dropped, not counted
        order("o7", "c1", "p-book", 1, "10", T0.plusSeconds(10));
        WindowStore<String, Long> store = driver.getWindowStore(LabTopology.CATEGORY_COUNTS_STORE);
        try (WindowStoreIterator<Long> it = store.fetch("books", T0, T0)) {
            assertThat(it.next().value).isEqualTo(2L);
        }
    }

    @Test
    void paymentJoinsOrderOnlyInsideTheJoinWindow() throws Exception {
        order("o1", "c1", "p-book", 1, "40", T0);
        order("o2", "c1", "p-book", 1, "70", T0);
        payments.pipeInput("o1", json(new Payment("pay-1", "o1", new BigDecimal("40"))), T0.plus(Duration.ofMinutes(2)));
        payments.pipeInput("o2", json(new Payment("pay-2", "o2", new BigDecimal("70"))), T0.plus(Duration.ofMinutes(6)));

        Map<String, String> paid = output(LabTopology.ORDERS_PAID).readKeyValuesToMap();
        assertThat(paid).containsOnlyKeys("o1");
        PaidOrder p = mapper.readValue(paid.get("o1"), PaidOrder.class);
        assertThat(p.paymentId()).isEqualTo("pay-1");
        assertThat(p.amountMatches()).isTrue();
    }

    @Test
    void poisonPillIsSkipped_logAndContinue() {
        orders.pipeInput("bad", "{not json", T0);
        order("o1", "c1", "p-book", 1, "40", T0);
        assertThat(output(LabTopology.ORDERS_ENRICHED).readKeyValuesToMap()).containsOnlyKeys("c1");
    }

    // ── helpers ─────────────────────────────────────────────────────────
    private void order(String id, String customer, String product, int qty, String amount, Instant ts) {
        orders.pipeInput(id, json(new Order(id, customer, product, qty, new BigDecimal(amount))), ts);
    }

    private TestOutputTopic<String, String> output(String topic) {
        StringDeserializer d = new StringDeserializer();
        return driver.createOutputTopic(topic, d, d);
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
