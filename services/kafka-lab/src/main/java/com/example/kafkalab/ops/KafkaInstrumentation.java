package com.example.kafkalab.ops;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.record.TimestampType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerConsumerListener;
import org.springframework.kafka.core.MicrometerProducerListener;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.AbstractMessageListenerContainer;
import org.springframework.kafka.listener.RecordInterceptor;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;

/**
 * Instruments every Kafka client this app builds BY HAND (Boot only instruments its own auto-configured
 * factories, and this lab builds all of them explicitly):
 *
 * <ol>
 *   <li><b>Client metrics</b> — {@code MicrometerProducerListener}/{@code MicrometerConsumerListener} bind the
 *       Kafka client's own metrics ({@code kafka.producer.*}, {@code kafka.consumer.*}: record-send-rate,
 *       request-latency, records-lag-max, …) to Micrometer → {@code /actuator/prometheus}.</li>
 *   <li><b>Observation</b> on templates and containers → timers {@code spring.kafka.template} /
 *       {@code spring.kafka.listener} AND tracing: the producer injects W3C {@code traceparent} into the
 *       record headers, the container extracts it and continues the trace.</li>
 *   <li><b>End-to-end latency</b> — a {@link RecordInterceptor} on record listeners:
 *       now − record timestamp → timer {@code kafka.lab.e2e.latency{topic}}.</li>
 * </ol>
 *
 * The MeterRegistry is resolved LAZILY (when a client is actually created / a record arrives): asking for it
 * inside a BeanPostProcessor would create it before its own customizers/post-processors are registered.
 * Not covered: raw {@code new KafkaProducer/KafkaConsumer} (benchmark, DLT replayer) — use
 * {@code KafkaClientMetrics} directly for those. Kafka Streams is covered by Boot's
 * {@code KafkaStreamsMicrometerListener} ({@code kafka.stream.*}).
 */
public class KafkaInstrumentation implements BeanPostProcessor {

    private final ObjectProvider<MeterRegistry> registry;
    private final EndToEndLatencyInterceptor latency;

    KafkaInstrumentation(ObjectProvider<MeterRegistry> registry) {
        this.registry = registry;
        this.latency = new EndToEndLatencyInterceptor(registry);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof DefaultKafkaProducerFactory<?, ?> pf) {
            instrument(pf, beanName);
        } else if (bean instanceof DefaultKafkaConsumerFactory<?, ?> cf) {
            instrument(cf, beanName);
        } else if (bean instanceof KafkaTemplate<?, ?> template) {
            template.setObservationEnabled(true);
            if (template.getProducerFactory() instanceof DefaultKafkaProducerFactory<?, ?> pf) {
                instrument(pf, beanName);           // factories created inline, not as beans
            }
        } else if (bean instanceof AbstractKafkaListenerContainerFactory<?, ?, ?> factory) {
            factory.getContainerProperties().setObservationEnabled(true);
            if (!Boolean.TRUE.equals(factory.isBatchListener())) {
                ((AbstractKafkaListenerContainerFactory) factory).setRecordInterceptor(latency);
            }
            if (factory.getConsumerFactory() instanceof DefaultKafkaConsumerFactory<?, ?> cf) {
                instrument(cf, beanName);
            }
        } else if (bean instanceof AbstractMessageListenerContainer<?, ?> container) {
            container.getContainerProperties().setObservationEnabled(true);   // e.g. the reply container
        }
        return bean;
    }

    private <K, V> void instrument(DefaultKafkaProducerFactory<K, V> pf, String name) {
        if (pf.getListeners().stream().noneMatch(LazyProducerMetrics.class::isInstance)) {
            pf.addListener(new LazyProducerMetrics<>(registry, name));
        }
    }

    private <K, V> void instrument(DefaultKafkaConsumerFactory<K, V> cf, String name) {
        if (cf.getListeners().stream().noneMatch(LazyConsumerMetrics.class::isInstance)) {
            cf.addListener(new LazyConsumerMetrics<>(registry, name));
        }
    }

    /** All meters of one name must have the same tag KEYS (Prometheus rule) → always tag "factory". */
    private static List<Tag> tags(String factory) {
        return List.of(Tag.of("factory", factory));
    }

    static final class LazyProducerMetrics<K, V> implements ProducerFactory.Listener<K, V> {
        private final ObjectProvider<MeterRegistry> registry;
        private final String factory;
        private volatile MicrometerProducerListener<K, V> delegate;

        LazyProducerMetrics(ObjectProvider<MeterRegistry> registry, String factory) {
            this.registry = registry;
            this.factory = factory;
        }

        private MicrometerProducerListener<K, V> delegate() {
            if (delegate == null) {
                synchronized (this) {
                    if (delegate == null) {
                        delegate = new MicrometerProducerListener<>(registry.getObject(), tags(factory));
                    }
                }
            }
            return delegate;
        }

        @Override
        public void producerAdded(String id, Producer<K, V> producer) {
            delegate().producerAdded(id, producer);
        }

        @Override
        public void producerRemoved(String id, Producer<K, V> producer) {
            delegate().producerRemoved(id, producer);
        }
    }

    static final class LazyConsumerMetrics<K, V> implements ConsumerFactory.Listener<K, V> {
        private final ObjectProvider<MeterRegistry> registry;
        private final String factory;
        private volatile MicrometerConsumerListener<K, V> delegate;

        LazyConsumerMetrics(ObjectProvider<MeterRegistry> registry, String factory) {
            this.registry = registry;
            this.factory = factory;
        }

        private MicrometerConsumerListener<K, V> delegate() {
            if (delegate == null) {
                synchronized (this) {
                    if (delegate == null) {
                        delegate = new MicrometerConsumerListener<>(registry.getObject(), tags(factory));
                    }
                }
            }
            return delegate;
        }

        @Override
        public void consumerAdded(String id, Consumer<K, V> consumer) {
            delegate().consumerAdded(id, consumer);
        }

        @Override
        public void consumerRemoved(String id, Consumer<K, V> consumer) {
            delegate().consumerRemoved(id, consumer);
        }
    }

    /**
     * End-to-end latency = consume time − record timestamp (CreateTime = set by the producer).
     * Includes producer batching, broker, consumer lag and poll time — the number the business feels.
     * Caveats: clock skew between hosts; replays/retries of old records show huge values (by design).
     */
    static final class EndToEndLatencyInterceptor implements RecordInterceptor<Object, Object> {
        private final ObjectProvider<MeterRegistry> registry;
        private final Map<String, Timer> timers = new ConcurrentHashMap<>();

        EndToEndLatencyInterceptor(ObjectProvider<MeterRegistry> registry) {
            this.registry = registry;
        }

        @Override
        public ConsumerRecord<Object, Object> intercept(ConsumerRecord<Object, Object> record,
                                                        Consumer<Object, Object> consumer) {
            if (record.timestampType() == TimestampType.CREATE_TIME) {
                long ms = System.currentTimeMillis() - record.timestamp();
                if (ms >= 0) {
                    timers.computeIfAbsent(record.topic(), topic -> Timer.builder("kafka.lab.e2e.latency")
                                    .description("Producer timestamp → listener invocation")
                                    .tag("topic", topic)
                                    .publishPercentiles(0.5, 0.95, 0.99)
                                    .register(registry.getObject()))
                            .record(ms, TimeUnit.MILLISECONDS);
                }
            }
            return record;
        }
    }
}
