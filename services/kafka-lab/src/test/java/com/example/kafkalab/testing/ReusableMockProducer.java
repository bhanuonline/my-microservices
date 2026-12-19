package com.example.kafkalab.testing;

import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.common.serialization.StringSerializer;

/**
 * A {@link MockProducer} that survives {@code close()}.
 *
 * <p>Gotcha: {@code KafkaTemplate} CLOSES the producer after every send unless the factory hands out a
 * shared producer (DefaultKafkaProducerFactory does that by wrapping it). {@code MockProducerFactory(() -> mock)}
 * returns the raw mock → the 2nd send fails with "MockProducer is already closed". Ignoring close() keeps one
 * mock, and so one {@code history()}, for the whole test.
 */
public class ReusableMockProducer extends MockProducer<String, String> {

    private int closeCalls;

    public ReusableMockProducer(boolean autoComplete) {
        super(autoComplete, new StringSerializer(), new StringSerializer());
    }

    @Override
    public void close() {
        closeCalls++;
    }

    @Override
    public void close(java.time.Duration timeout) {
        closeCalls++;
    }

    public int closeCalls() {
        return closeCalls;
    }
}
