package com.example.kafkalab.streams;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.Properties;

import org.apache.kafka.common.serialization.Serde;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.errors.LogAndContinueExceptionHandler;
import org.apache.kafka.streams.kstream.Branched;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.GlobalKTable;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.JoinWindows;
import org.apache.kafka.streams.kstream.Joined;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.KTable;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.kstream.StreamJoined;
import org.apache.kafka.streams.kstream.Suppressed;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.state.Stores;
import org.apache.kafka.streams.state.WindowStore;
import org.springframework.kafka.support.serializer.JsonSerde;

import com.example.kafkalab.streams.StreamsModel.Customer;
import com.example.kafkalab.streams.StreamsModel.CustomerTotals;
import com.example.kafkalab.streams.StreamsModel.EnrichedOrder;
import com.example.kafkalab.streams.StreamsModel.Order;
import com.example.kafkalab.streams.StreamsModel.PaidOrder;
import com.example.kafkalab.streams.StreamsModel.Payment;
import com.example.kafkalab.streams.StreamsModel.Product;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The whole Phase 8 topology, as a plain class (no Spring) so {@code TopologyTestDriver} can run it.
 *
 * <pre>
 *  lab.streams.orders (key orderId)
 *     │ processValues(DedupeProcessor, store order-dedupe)            ← Processor API + state store + punctuator
 *     │ split ─► invalid (amount ≤ 0, qty ≤ 0, missing ids) ─► lab.streams.orders.invalid
 *     ▼ valid
 *     ├─ filter(amount ≥ 500).mapValues ─► lab.streams.orders.large  ← STATELESS
 *     ├─ join(payments, ±5 min window) ─► lab.streams.orders.paid    ← KStream–KStream windowed join
 *     └─ leftJoin(products GlobalKTable)                               ← no co-partitioning needed
 *          selectKey(customerId)                                       ← key change ⇒ repartition topic
 *          leftJoin(customers KTable)                                  ← KStream–KTable join
 *          ─► lab.streams.orders.enriched
 *          ├─ groupByKey.aggregate ─► store customer-totals ─► lab.streams.customer-totals   ← STATEFUL
 *          └─ groupBy(category).windowedBy(1 min tumbling, 10 s grace).count
 *               ─► store category-counts ─► suppress(untilWindowCloses) ─► lab.streams.category-counts ← WINDOWING
 * </pre>
 */
public class LabTopology {

    // topics
    public static final String ORDERS = "lab.streams.orders";
    public static final String PAYMENTS = "lab.streams.payments";
    public static final String CUSTOMERS = "lab.streams.customers";
    public static final String PRODUCTS = "lab.streams.products";
    public static final String ORDERS_INVALID = "lab.streams.orders.invalid";
    public static final String ORDERS_LARGE = "lab.streams.orders.large";
    public static final String ORDERS_ENRICHED = "lab.streams.orders.enriched";
    public static final String ORDERS_PAID = "lab.streams.orders.paid";
    public static final String CUSTOMER_TOTALS = "lab.streams.customer-totals";
    public static final String CATEGORY_COUNTS = "lab.streams.category-counts";

    // state stores (queryable by name = interactive queries)
    public static final String DEDUPE_STORE = "order-dedupe";
    public static final String CUSTOMERS_STORE = "customers-table";
    public static final String PRODUCTS_STORE = "products-global";
    public static final String CUSTOMER_TOTALS_STORE = "customer-totals";
    public static final String CATEGORY_COUNTS_STORE = "category-counts";

    public static final BigDecimal LARGE_ORDER = new BigDecimal("500");
    public static final Duration DEDUPE_TTL = Duration.ofMinutes(10);
    public static final Duration WINDOW = Duration.ofMinutes(1);
    public static final Duration GRACE = Duration.ofSeconds(10);
    public static final Duration PAYMENT_WINDOW = Duration.ofMinutes(5);
    public static final Duration PAYMENT_GRACE = Duration.ofSeconds(30);

    private final ObjectMapper mapper;

    public LabTopology(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * Settings shared by the app and the tests. Two that matter for a DEMO:
     * <ul>
     *   <li>{@code statestore.cache.max.bytes=0}: no record cache → every KTable update is emitted downstream
     *       (default 10 MB cache de-duplicates updates per key until commit/flush).</li>
     *   <li>{@code commit.interval.ms=100}: default is 30 s with at_least_once (100 ms with exactly_once_v2).</li>
     * </ul>
     */
    public static Properties commonProps() {
        Properties p = new Properties();
        p.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        p.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        // Poison pill on an input topic → log + skip (default LogAndFail would kill the stream thread).
        p.put(StreamsConfig.DEFAULT_DESERIALIZATION_EXCEPTION_HANDLER_CLASS_CONFIG, LogAndContinueExceptionHandler.class);
        p.put(StreamsConfig.STATESTORE_CACHE_MAX_BYTES_CONFIG, 0);
        p.put(StreamsConfig.COMMIT_INTERVAL_MS_CONFIG, 100);
        return p;
    }

    public KStream<String, Order> build(StreamsBuilder builder) {
        Serde<String> str = Serdes.String();
        Serde<Order> orderSerde = json(Order.class);
        Serde<Payment> paymentSerde = json(Payment.class);
        Serde<Customer> customerSerde = json(Customer.class);
        Serde<Product> productSerde = json(Product.class);
        Serde<EnrichedOrder> enrichedSerde = json(EnrichedOrder.class);
        Serde<CustomerTotals> totalsSerde = json(CustomerTotals.class);
        Serde<PaidOrder> paidSerde = json(PaidOrder.class);

        // ── source + Processor API dedupe ───────────────────────────────
        builder.addStateStore(Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(DEDUPE_STORE), str, Serdes.Long()));
        KStream<String, Order> orders = builder
                .stream(ORDERS, Consumed.with(str, orderSerde).withName("orders-source"))
                .processValues(() -> new DedupeProcessor(DEDUPE_STORE, DEDUPE_TTL), Named.as("dedupe"), DEDUPE_STORE);

        // ── stateless: validate (split/branch), filter, mapValues ──────
        Map<String, KStream<String, Order>> branches = orders.split(Named.as("orders-"))
                .branch((id, o) -> !isValid(o),
                        Branched.withConsumer(invalid -> invalid.to(ORDERS_INVALID, Produced.with(str, orderSerde)), "invalid"))
                .defaultBranch(Branched.as("valid"));
        KStream<String, Order> valid = branches.get("orders-valid");

        valid.filter((id, o) -> o.amount().compareTo(LARGE_ORDER) >= 0, Named.as("large-orders"))
                .mapValues(o -> "LARGE order " + o.orderId() + " customer=" + o.customerId() + " amount=" + o.amount(),
                        Named.as("large-order-alert"))
                .to(ORDERS_LARGE, Produced.with(str, str));

        // ── KStream–KStream windowed join: order ⋈ payment within ±5 min ─
        // Both topics keyed by orderId with the same partition count (co-partitioned) → no repartition.
        KStream<String, Payment> payments = builder.stream(PAYMENTS, Consumed.with(str, paymentSerde).withName("payments-source"));
        valid.join(payments, PaidOrder::of,
                        JoinWindows.ofTimeDifferenceAndGrace(PAYMENT_WINDOW, PAYMENT_GRACE),
                        StreamJoined.with(str, orderSerde, paymentSerde).withName("order-payment").withStoreName("order-payment-join"))
                .to(ORDERS_PAID, Produced.with(str, paidSerde));

        // ── tables ──────────────────────────────────────────────────────
        // GlobalKTable: EVERY instance holds ALL products → join on any field, no co-partitioning.
        GlobalKTable<String, Product> products = builder.globalTable(PRODUCTS, Consumed.with(str, productSerde),
                Materialized.<String, Product, KeyValueStore<Bytes, byte[]>>as(PRODUCTS_STORE));
        // KTable: each instance holds only its partitions → the stream must be keyed (and partitioned) like it.
        KTable<String, Customer> customers = builder.table(CUSTOMERS, Consumed.with(str, customerSerde),
                Materialized.<String, Customer, KeyValueStore<Bytes, byte[]>>as(CUSTOMERS_STORE));

        // ── enrichment: GlobalKTable lookup → re-key → KTable join ──────
        KStream<String, EnrichedOrder> enriched = valid
                .leftJoin(products, (orderId, o) -> o.productId(), EnrichedOrder::of, Named.as("join-product"))
                .selectKey((orderId, e) -> e.customerId(), Named.as("key-by-customer"))
                .leftJoin(customers, EnrichedOrder::withCustomer,
                        Joined.with(str, enrichedSerde, customerSerde).withName("join-customer"));
        enriched.to(ORDERS_ENRICHED, Produced.with(str, enrichedSerde));

        // ── stateful aggregation → queryable KTable ─────────────────────
        KTable<String, CustomerTotals> totals = enriched
                .groupByKey(Grouped.with(str, enrichedSerde))            // already keyed + partitioned by customer
                .aggregate(CustomerTotals::empty, (customerId, e, agg) -> agg.add(customerId, e),
                        Materialized.<String, CustomerTotals, KeyValueStore<Bytes, byte[]>>as(CUSTOMER_TOTALS_STORE)
                                .withKeySerde(str).withValueSerde(totalsSerde));
        totals.toStream(Named.as("totals-changelog")).to(CUSTOMER_TOTALS, Produced.with(str, totalsSerde));

        // ── windowing: orders per category per minute, final result only ─
        enriched.groupBy((customerId, e) -> e.category(), Grouped.with("by-category", str, enrichedSerde))
                .windowedBy(TimeWindows.ofSizeAndGrace(WINDOW, GRACE))
                .count(Materialized.<String, Long, WindowStore<Bytes, byte[]>>as(CATEGORY_COUNTS_STORE)
                        .withKeySerde(str).withValueSerde(Serdes.Long())
                        .withRetention(Duration.ofHours(1)))              // keep closed windows queryable
                .suppress(Suppressed.untilWindowCloses(Suppressed.BufferConfig.unbounded()).withName("final-counts"))
                .toStream((windowedCategory, n) -> windowedCategory.key() + "@" + windowedCategory.window().startTime())
                .mapValues(n -> Long.toString(n))
                .to(CATEGORY_COUNTS, Produced.with(str, str));

        return valid;
    }

    static boolean isValid(Order o) {
        return o != null && o.orderId() != null && o.customerId() != null && o.productId() != null
                && o.quantity() > 0 && o.amount() != null && o.amount().signum() > 0;
    }

    private <T> Serde<T> json(Class<T> type) {
        // No __TypeId__ headers: the topic decides the type (Phase 4 discussion).
        return new JsonSerde<>(type, mapper).noTypeInfo().ignoreTypeHeaders();
    }
}
