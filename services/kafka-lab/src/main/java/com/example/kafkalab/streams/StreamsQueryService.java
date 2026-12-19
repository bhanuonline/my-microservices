package com.example.kafkalab.streams;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.KeyQueryMetadata;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StoreQueryParameters;
import org.apache.kafka.streams.errors.InvalidStateStoreException;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.QueryableStoreType;
import org.apache.kafka.streams.state.QueryableStoreTypes;
import org.apache.kafka.streams.state.ReadOnlyKeyValueStore;
import org.apache.kafka.streams.state.ReadOnlyWindowStore;
import org.apache.kafka.streams.state.WindowStoreIterator;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.example.kafkalab.streams.StreamsModel.Customer;
import com.example.kafkalab.streams.StreamsModel.CustomerTotals;
import com.example.kafkalab.streams.StreamsModel.Product;

/**
 * Interactive queries: read the app's LOCAL state stores directly (no output topic, no DB).
 *
 * <p>Each instance only has the stores of ITS tasks (partitions). With N instances, a key lives on one of
 * them: {@code queryMetadataForKey} says which ({@code application.server}), and you forward the request
 * there. GlobalKTable stores are complete on every instance. While rebalancing/restoring, store access
 * throws {@link InvalidStateStoreException} → 503 + retry.
 */
@Service
public class StreamsQueryService {

    private final StreamsBuilderFactoryBean factoryBean;

    public StreamsQueryService(StreamsBuilderFactoryBean factoryBean) {
        this.factoryBean = factoryBean;
    }

    public Map<String, Object> customerTotals(String customerId) {
        KafkaStreams streams = running();
        CustomerTotals totals = store(streams, LabTopology.CUSTOMER_TOTALS_STORE,
                QueryableStoreTypes.<String, CustomerTotals>keyValueStore()).get(customerId);
        KeyQueryMetadata md = streams.queryMetadataForKey(LabTopology.CUSTOMER_TOTALS_STORE, customerId,
                Serdes.String().serializer());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customerId", customerId);
        out.put("totals", totals);
        out.put("partition", md.partition());
        out.put("activeHost", md.activeHost().host() + ":" + md.activeHost().port());
        return out;
    }

    public List<CustomerTotals> allCustomerTotals() {
        ReadOnlyKeyValueStore<String, CustomerTotals> store = store(running(), LabTopology.CUSTOMER_TOTALS_STORE,
                QueryableStoreTypes.keyValueStore());
        List<CustomerTotals> all = new ArrayList<>();
        try (KeyValueIterator<String, CustomerTotals> it = store.all()) {   // iterators MUST be closed (RocksDB)
            it.forEachRemaining(kv -> all.add(kv.value));
        }
        return all;
    }

    /** Per-minute counts for a category, including the still-open window (the store is pre-suppress). */
    public List<Map<String, Object>> categoryCounts(String category, int minutes) {
        ReadOnlyWindowStore<String, Long> store = store(running(), LabTopology.CATEGORY_COUNTS_STORE,
                QueryableStoreTypes.windowStore());
        Instant to = Instant.now();
        List<Map<String, Object>> out = new ArrayList<>();
        try (WindowStoreIterator<Long> it = store.fetch(category, to.minus(Duration.ofMinutes(minutes)), to)) {
            while (it.hasNext()) {
                KeyValue<Long, Long> kv = it.next();      // key = window start (epoch ms)
                out.add(Map.of("windowStart", Instant.ofEpochMilli(kv.key).toString(), "count", kv.value));
            }
        }
        return out;
    }

    public Customer customer(String customerId) {
        return store(running(), LabTopology.CUSTOMERS_STORE, QueryableStoreTypes.<String, Customer>keyValueStore())
                .get(customerId);
    }

    public Product product(String productId) {
        return store(running(), LabTopology.PRODUCTS_STORE, QueryableStoreTypes.<String, Product>keyValueStore())
                .get(productId);
    }

    public String topology() {
        if (factoryBean.getTopology() == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "topology not built yet");
        }
        return factoryBean.getTopology().describe().toString();
    }

    public KafkaStreams.State state() {
        KafkaStreams streams = factoryBean.getKafkaStreams();
        return streams == null ? KafkaStreams.State.CREATED : streams.state();
    }

    public List<String> threads() {
        KafkaStreams streams = factoryBean.getKafkaStreams();
        if (streams == null) {
            return List.of();
        }
        return streams.metadataForLocalThreads().stream()
                .map(t -> t.threadName() + " " + t.threadState() + " active=" + t.activeTasks().stream()
                        .map(task -> task.taskId() + task.topicPartitions().toString()).toList())
                .toList();
    }

    private KafkaStreams running() {
        KafkaStreams streams = factoryBean.getKafkaStreams();
        if (streams == null || streams.state() != KafkaStreams.State.RUNNING) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Kafka Streams not RUNNING (state=" + state() + ") — retry shortly");
        }
        return streams;
    }

    private static <T> T store(KafkaStreams streams, String name, QueryableStoreType<T> type) {
        try {
            return streams.store(StoreQueryParameters.fromNameAndType(name, type));
        } catch (InvalidStateStoreException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "store " + name + " not queryable right now (rebalance/restore): " + e.getMessage());
        }
    }
}
