package com.example.kafkalab.errors;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Replays a DLT back to its main topic — typically after the bug was fixed.
 *
 * <p>Runs a short-lived consumer in its own group ({@code lab-dlt-replayer-<source>}): it reads everything
 * after its last committed offset, re-publishes each record, then commits. So every DLT record is
 * replayed once, and running it again only replays NEW dead letters.
 *
 * <p>Headers: the {@code kafka_dlt-*} and {@code retry_topic-*} headers are dropped (otherwise the
 * retry machinery would think the record is already on its last attempt); {@code x-replayed-from} is added.
 */
@Service
public class DltReplayer {

    private final ConsumerFactory<String, String> consumerFactory;
    private final KafkaTemplate<String, String> template;
    private final ErrorLog errorLog;
    private final Map<String, String[]> sources; // source → {dlt topic, main topic}

    public DltReplayer(ConsumerFactory<String, String> stringConsumerFactory,
                       KafkaTemplate<String, String> stringKafkaTemplate, ErrorLog errorLog, KafkaLabProperties props) {
        this.consumerFactory = stringConsumerFactory;
        this.template = stringKafkaTemplate;
        this.errorLog = errorLog;
        String blocking = props.topics().errorsBlocking().name();
        String nonblocking = props.topics().errorsNonblocking().name();
        this.sources = Map.of(
                "blocking", new String[]{blocking + ErrorsConfig.DLT_SUFFIX, blocking},
                "nonblocking", new String[]{nonblocking + "-dlt", nonblocking});
    }

    public Result replay(String source) {
        String[] topics = sources.get(source);
        if (topics == null) {
            throw new IllegalArgumentException("source must be blocking | nonblocking");
        }
        String dltTopic = topics[0];
        String mainTopic = topics[1];

        // Phase 11 (testability): ask the FACTORY for the consumer instead of `new KafkaConsumer<>(cfg)`.
        // Same config at runtime, but a unit test can pass a MockConsumerFactory → no broker needed
        // (see DltReplayerMockTest). Overrides here win over the factory's config.
        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        overrides.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");

        List<String> replayed = new ArrayList<>();
        try (Consumer<String, String> consumer =
                     consumerFactory.createConsumer("lab-dlt-replayer-" + source, null, null, overrides)) {
            consumer.subscribe(List.of(dltTopic));
            int emptyPolls = 0;
            long deadline = System.currentTimeMillis() + 10_000;
            // First polls may be empty while the group joins → wait for a few empty polls in a row.
            while (emptyPolls < 4 && System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                if (records.isEmpty()) {
                    emptyPolls++;
                    continue;
                }
                emptyPolls = 0;
                for (ConsumerRecord<String, String> r : records) {
                    ProducerRecord<String, String> out = new ProducerRecord<>(mainTopic, r.key(), r.value());
                    for (Header h : r.headers()) {
                        if (!h.key().startsWith("kafka_dlt-") && !h.key().startsWith("retry_topic-")) {
                            out.headers().add(h);
                        }
                    }
                    out.headers().add("x-replayed-from", (dltTopic + "@" + r.offset()).getBytes(StandardCharsets.UTF_8));
                    template.send(out).join();   // send BEFORE committing: crash → replay again (at-least-once)
                    replayed.add(r.value());
                    errorLog.event(source, Command.parse(r.value()).id(), "REPLAYED", mainTopic, 0, "from " + dltTopic);
                }
                consumer.commitSync();
            }
        }
        return new Result(source, dltTopic, mainTopic, replayed.size(), replayed);
    }

    @io.swagger.v3.oas.annotations.media.Schema(name = "ReplayResult")   // unique OpenAPI name (simple names clash across packages)
    public record Result(String source, String from, String to, int replayed, List<String> values) {
    }
}
