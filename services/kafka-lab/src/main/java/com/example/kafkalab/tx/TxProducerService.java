package com.example.kafkalab.tx;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.RecordMetadata;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Transactional producer demos on {@code lab.tx.events}.
 *
 * <pre>
 * commit       N sends in one transaction → committed  → both observers see N
 * abort        N sends, then an exception  → aborted    → read_uncommitted sees N, read_committed 0
 * slow-commit  N sends, wait delayMs, commit           → read_uncommitted sees them at once,
 *                                                         read_committed only after the commit
 * plain        N non-transactional sends               → both see N immediately
 * </pre>
 *
 * All records of one call use the same key → same partition, so offsets show the commit/abort
 * MARKERS: each transaction ends with a control record that takes one offset but is never delivered.
 */
@Service
public class TxProducerService {

    private final KafkaTemplate<String, String> txTemplate;
    private final KafkaTemplate<String, String> plainTemplate;
    private final String topic;

    public TxProducerService(@Qualifier("txKafkaTemplate") KafkaTemplate<String, String> txTemplate,
                             KafkaTemplate<String, String> plainTemplate, KafkaLabProperties props) {
        this.txTemplate = txTemplate;
        this.plainTemplate = plainTemplate;
        this.topic = props.topics().txEvents().name();
    }

    public Result produce(String mode, int count, long delayMs) {
        String run = mode + "-" + UUID.randomUUID().toString().substring(0, 6);
        List<Long> offsets = new ArrayList<>();
        Integer partition = null;
        String outcome;

        switch (mode) {
            case "plain" -> {
                for (int i = 1; i <= count; i++) {
                    RecordMetadata md = plainTemplate.send(topic, run, run + "#" + i).join().getRecordMetadata();
                    offsets.add(md.offset());
                    partition = md.partition();
                }
                outcome = "no transaction";
            }
            case "commit", "slow-commit" -> {
                List<RecordMetadata> mds = txTemplate.executeInTransaction(ops -> {
                    List<RecordMetadata> list = sendAll(ops, run, count);
                    if (mode.equals("slow-commit")) {
                        sleep(delayMs);  // transaction stays OPEN → read_committed is held at the LSO
                    }
                    return list;
                });  // returns normally → commitTransaction()
                for (RecordMetadata md : mds) {
                    offsets.add(md.offset());
                    partition = md.partition();
                }
                outcome = "committed";
            }
            case "abort" -> {
                List<RecordMetadata> sent = new ArrayList<>();
                try {
                    txTemplate.executeInTransaction(ops -> {
                        sent.addAll(sendAll(ops, run, count));
                        throw new IllegalStateException("business rule violated after sending → abort");
                    });
                } catch (IllegalStateException expected) {
                    // exception escapes executeInTransaction → abortTransaction()
                }
                for (RecordMetadata md : sent) {
                    offsets.add(md.offset());
                    partition = md.partition();
                }
                outcome = "aborted";
            }
            default -> throw new IllegalArgumentException("mode must be plain | commit | abort | slow-commit");
        }
        return new Result(mode, run, outcome, partition, offsets);
    }

    /** Within a transaction: send, then flush so the offsets are known before commit/abort. */
    private List<RecordMetadata> sendAll(KafkaOperations<String, String> ops, String run, int count) {
        List<CompletableFuture<SendResult<String, String>>> futures = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            futures.add(ops.send(topic, run, run + "#" + i));
        }
        ops.flush();
        return futures.stream().map(f -> f.join().getRecordMetadata()).toList();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(Math.max(0, Math.min(ms, 20_000)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** {@code run}: value prefix of this call's records, to find them in GET /kafka/tx/seen. */
    @io.swagger.v3.oas.annotations.media.Schema(name = "TxProduceResult")   // unique OpenAPI name (simple names clash across packages)
    public record Result(String mode, String run, String outcome, Integer partition, List<Long> offsets) {
    }
}
