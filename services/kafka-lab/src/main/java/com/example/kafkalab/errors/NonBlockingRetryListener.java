package com.example.kafkalab.errors;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.retrytopic.TopicSuffixingStrategy;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;

import com.example.kafkalab.errors.ProcessingExceptions.FatalProcessingException;

/**
 * Non-blocking retries with {@code @RetryableTopic}.
 *
 * <pre>
 * lab.errors.nonblocking            attempt 1   ─fail→ publish to retry-0 (header: due time)
 * lab.errors.nonblocking-retry-0    attempt 2   (consumed ≥ 500 ms later)  ─fail→ retry-1
 * lab.errors.nonblocking-retry-1    attempt 3   (≥ 1 s later)               ─fail→ retry-2
 * lab.errors.nonblocking-retry-2    attempt 4   (≥ 2 s later)               ─fail→ -dlt
 * lab.errors.nonblocking-dlt        @DltHandler
 * </pre>
 *
 * The main topic keeps flowing while a record waits in a retry topic → no head-of-line blocking,
 * BUT ordering is lost: a later record for the same key can be processed before the retried one.
 * A retry topic consumer that sees a record "not due yet" pauses that partition until it is due.
 */
@Component
public class NonBlockingRetryListener {

    public static final String FLOW = "nonblocking";

    private final CommandProcessor processor;
    private final ErrorLog errorLog;

    public NonBlockingRetryListener(CommandProcessor processor, ErrorLog errorLog) {
        this.processor = processor;
        this.errorLog = errorLog;
    }

    @RetryableTopic(
            attempts = "4",                                            // 1 + 3 retries
            backoff = @Backoff(delay = 500, multiplier = 2.0, maxDelay = 5_000),
            exclude = FatalProcessingException.class,                  // not retryable → DLT directly
            topicSuffixingStrategy = TopicSuffixingStrategy.SUFFIX_WITH_INDEX_VALUE,
            numPartitions = "3",
            replicationFactor = "1",
            kafkaTemplate = "stringKafkaTemplate")
    @KafkaListener(
            id = "errors-nonblocking",
            groupId = "lab-errors-nonblocking",
            topics = "${kafka-lab.topics.errors-nonblocking.name}")
    public void onCommand(ConsumerRecord<String, String> record) {
        processor.process(FLOW, record.topic(), record.value());
    }

    /** Runs for records that land in {@code -dlt}. If THIS throws, the record is logged and dropped. */
    @DltHandler
    public void onDlt(ConsumerRecord<String, String> record) {
        errorLog.dlt(FLOW, record);
        errorLog.event(FLOW, Command.parse(record.value()).id(), "DLT_RECEIVED", record.topic(), 0, "via @DltHandler");
    }
}
