package com.example.kafkalab.basic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.SerializationException;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.mock.MockProducerFactory;

import com.example.kafkalab.basic.BasicProducer.KafkaSendException;
import com.example.kafkalab.testing.LabTestProperties;
import com.example.kafkalab.testing.ReusableMockProducer;

/**
 * Level 1 of the test pyramid: a UNIT test of producer code with Kafka's {@link MockProducer}.
 * No broker, no Spring context, runs in milliseconds.
 *
 * <ul>
 *   <li>{@code autoComplete=true}: every send succeeds immediately (happy path).</li>
 *   <li>{@code autoComplete=false}: sends stay pending until the test calls {@code completeNext()} or
 *       {@code errorNext(e)}, so it can drive broker failures deterministically.</li>
 *   <li>{@code history()}: every record the code sent, to assert topic, key, value and headers.</li>
 * </ul>
 * Spring's {@link MockProducerFactory} plugs the mock into a real {@link KafkaTemplate}.
 */
class BasicProducerMockTest {

    @Test
    void sendsKeyAndValueToTheConfiguredTopic_andReturnsTheReceipt() {
        ReusableMockProducer mock = new ReusableMockProducer(true);
        BasicProducer producer = producerOn(mock);

        BasicProducer.SendReceipt first = producer.send("user-1", "hello");
        BasicProducer.SendReceipt second = producer.send("user-1", "again");

        assertThat(mock.history()).extracting(ProducerRecord::topic, ProducerRecord::key, ProducerRecord::value)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("lab.basic.messages", "user-1", "hello"),
                        org.assertj.core.groups.Tuple.tuple("lab.basic.messages", "user-1", "again"));
        assertThat(first.topic()).isEqualTo("lab.basic.messages");
        assertThat(second.offset()).isEqualTo(first.offset() + 1);   // MockProducer hands out offsets per partition
    }

    @Test
    void brokerRejection_becomesKafkaSendException_withTheRootCause() {
        ReusableMockProducer mock = new ReusableMockProducer(false);
        BasicProducer producer = producerOn(mock);

        // send() blocks on the ack → run it on another thread, then fail the pending send.
        CompletableFuture<BasicProducer.SendReceipt> call = CompletableFuture.supplyAsync(() -> producer.send("k", "huge"));
        await().atMost(Duration.ofSeconds(5)).until(() -> mock.history().size() == 1);
        assertThat(mock.errorNext(new RecordTooLargeException("record is 2 MB"))).isTrue();

        assertThatThrownBy(call::join)
                .hasCauseInstanceOf(KafkaSendException.class)
                .hasMessageContaining("Broker rejected the record")
                .hasRootCauseInstanceOf(RecordTooLargeException.class);
    }

    @Test
    void synchronousSendFailure_escapesTheCatchBlocks_aGapTheMockReveals() {
        // The real KafkaProducer reports most errors (incl. buffer-full TimeoutException) through the FUTURE,
        // but a SerializationException is thrown by send() ITSELF → BasicProducer's ExecutionException branch
        // never sees it; the caller gets the raw Kafka exception (GlobalErrorHandler then maps it to 503).
        ReusableMockProducer mock = new ReusableMockProducer(true);
        mock.sendException = new SerializationException("cannot serialize value");
        BasicProducer producer = producerOn(mock);

        assertThatThrownBy(() -> producer.send("k", "v"))
                .isNotInstanceOf(KafkaSendException.class)
                .isInstanceOf(SerializationException.class);
    }

    private static BasicProducer producerOn(MockProducer<String, String> mock) {
        // the template closes the producer after each send → ReusableMockProducer ignores close()
        KafkaTemplate<String, String> template = new KafkaTemplate<>(new MockProducerFactory<>(() -> mock));
        return new BasicProducer(template, LabTestProperties.defaults());
    }
}
