package com.example.kafkalab.serde;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.mapping.DefaultJackson2JavaTypeMapper;
import org.springframework.kafka.support.mapping.Jackson2JavaTypeMapper;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.util.backoff.FixedBackOff;

import com.example.kafkalab.config.KafkaLabProperties;
import com.example.kafkalab.serde.event.OrderEvent;
import com.example.kafkalab.serde.event.PaymentEvent;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Phase 4 serializers/deserializers, built as OBJECTS (not class names in a config map) so the
 * ObjectMapper and type mapping are explicit. The factories are told not to call
 * {@code configure()} on them again, so nothing in the config map can silently override them.
 *
 * <pre>
 * orders   : JsonSerializer + __TypeId__ header ("orderCreated")  →  ErrorHandlingDeserializer(JsonDeserializer + same mapping)
 * payments : JsonSerializer, NO type header                     →  ErrorHandlingDeserializer(JsonDeserializer → PaymentEvent, @JsonTypeInfo)
 * </pre>
 */
@Configuration
public class SerdeConfig {

    /**
     * Logical type ids ↔ classes. Decouples the wire format from Java class names: classes can be
     * renamed/moved, and non-Java consumers see a readable id. Must be the same on both sides.
     */
    static final Map<String, Class<?>> ORDER_TYPES = orderTypes();

    private static Map<String, Class<?>> orderTypes() {
        Map<String, Class<?>> m = new LinkedHashMap<>();
        m.put("orderCreated", OrderEvent.OrderCreated.class);
        m.put("orderPaid", OrderEvent.OrderPaid.class);
        m.put("orderShipped", OrderEvent.OrderShipped.class);
        m.put("orderCancelled", OrderEvent.OrderCancelled.class);
        return m;
    }

    static final String TRUSTED_PACKAGE = "com.example.kafkalab.serde.event";

    // ── topics ──────────────────────────────────────────────────────────
    @Bean
    public NewTopic serdeOrdersTopic(KafkaLabProperties props) {
        return topic(props.topics().serdeOrders());
    }

    @Bean
    public NewTopic serdePaymentsTopic(KafkaLabProperties props) {
        return topic(props.topics().serdePayments());
    }

    private static NewTopic topic(KafkaLabProperties.TopicSpec spec) {
        return TopicBuilder.name(spec.name()).partitions(spec.partitions()).replicas(spec.replicas())
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(spec.retentionMs())).build();
    }

    // ── ObjectMapper ────────────────────────────────────────────────────
    /**
     * Built from Boot's builder (NOT declared as an ObjectMapper bean — that would replace Boot's own):
     * JavaTimeModule with Instant as ISO-8601 text, and FAIL_ON_UNKNOWN_PROPERTIES=false → a NEWER
     * producer may add fields without breaking older consumers (forward compatibility).
     */
    private static ObjectMapper mapper(Jackson2ObjectMapperBuilder builder) {
        return builder.build();
    }

    // ── producers ───────────────────────────────────────────────────────
    @Bean
    public KafkaTemplate<String, Object> ordersJsonTemplate(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrap,
            Jackson2ObjectMapperBuilder jackson) {
        JsonSerializer<Object> serializer = new JsonSerializer<>(mapper(jackson));
        serializer.setAddTypeInfo(true);              // write __TypeId__ header
        serializer.setTypeMapper(orderTypeMapper());  // ... with the short id, not the FQCN
        return new KafkaTemplate<>(producerFactory(bootstrap, serializer));
    }

    @Bean
    public KafkaTemplate<String, Object> paymentsJsonTemplate(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrap,
            Jackson2ObjectMapperBuilder jackson) {
        JsonSerializer<Object> serializer = new JsonSerializer<>(mapper(jackson));
        serializer.setAddTypeInfo(false);  // like a non-Spring producer: type lives in the JSON (@JsonTypeInfo)
        return new KafkaTemplate<>(producerFactory(bootstrap, serializer));
    }

    private static ProducerFactory<String, Object> producerFactory(String bootstrap, JsonSerializer<Object> serializer) {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        cfg.put(ProducerConfig.ACKS_CONFIG, "all");
        DefaultKafkaProducerFactory<String, Object> pf =
                new DefaultKafkaProducerFactory<>(cfg, new StringSerializer(), serializer);
        pf.setConfigureSerializers(false);
        return pf;
    }

    // ── consumers ───────────────────────────────────────────────────────
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, Object> ordersJsonFactory(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrap,
            Jackson2ObjectMapperBuilder jackson, SerdeLog serdeLog) {
        JsonDeserializer<Object> json = new JsonDeserializer<>(mapper(jackson));
        json.setTypeMapper(orderTypeMapper());  // __TypeId__ header → class
        return containerFactory(consumerFactory(bootstrap, json), serdeLog);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, Object> paymentsJsonFactory(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrap,
            Jackson2ObjectMapperBuilder jackson, SerdeLog serdeLog) {
        // Always target PaymentEvent and IGNORE any __TypeId__ header; Jackson reads "type" from the JSON.
        JsonDeserializer<PaymentEvent> json = new JsonDeserializer<>(PaymentEvent.class, mapper(jackson), false);
        @SuppressWarnings("unchecked") // the container factory is <String, Object>; PaymentEvent is an Object
        JsonDeserializer<Object> asObject = (JsonDeserializer<Object>) (JsonDeserializer<?>) json;
        return containerFactory(consumerFactory(bootstrap, asObject), serdeLog);
    }

    private static DefaultJackson2JavaTypeMapper orderTypeMapper() {
        DefaultJackson2JavaTypeMapper typeMapper = new DefaultJackson2JavaTypeMapper();
        typeMapper.setIdClassMapping(ORDER_TYPES);
        // GOTCHA: a new type mapper defaults to TypePrecedence.INFERRED, and then JsonDeserializer
        // ignores the __TypeId__ header completely ("No type information in headers..."). The
        // deserializer's built-in mapper is set to TYPE_ID, but replacing the mapper loses that.
        typeMapper.setTypePrecedence(Jackson2JavaTypeMapper.TypePrecedence.TYPE_ID);
        // Unmapped ids are treated as class names; only these packages may be instantiated.
        // Never use "*" with untrusted producers: the header would choose which class Jackson builds.
        typeMapper.addTrustedPackages(TRUSTED_PACKAGE);
        return typeMapper;
    }

    private static ConsumerFactory<String, Object> consumerFactory(String bootstrap, JsonDeserializer<Object> json) {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        cfg.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        // ErrorHandlingDeserializer: if JSON parsing fails, DON'T throw inside poll() (that would fail
        // the same offset forever). Return null + put the exception in a header; the container then
        // hands the record to the error handler, which can skip / dead-letter it.
        var valueDeserializer = new ErrorHandlingDeserializer<>(json);
        DefaultKafkaConsumerFactory<String, Object> cf =
                new DefaultKafkaConsumerFactory<>(cfg, new StringDeserializer(), valueDeserializer, false);
        return cf;
    }

    private static ConcurrentKafkaListenerContainerFactory<String, Object> containerFactory(
            ConsumerFactory<String, Object> cf, SerdeLog serdeLog) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, Object>();
        factory.setConsumerFactory(cf);
        // Recoverer = what to do with a record that cannot be processed. Here: remember it and move on.
        // DeserializationException is never retried (it would fail the same way). Phase 5 adds
        // retries for other errors and a dead-letter topic.
        factory.setCommonErrorHandler(new DefaultErrorHandler(serdeLog::poisonPill, new FixedBackOff(0L, 0L)));
        return factory;
    }
}
