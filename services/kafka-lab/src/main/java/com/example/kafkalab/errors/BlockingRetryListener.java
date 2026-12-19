package com.example.kafkalab.errors;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Blocking retries: the error handling is entirely in {@code blockingRetryFactory}; the listener just
 * throws. A second listener (own group) watches the DLT so we can see what arrived there and why.
 */
@Component
public class BlockingRetryListener {

    public static final String FLOW = "blocking";

    private final CommandProcessor processor;
    private final ErrorLog errorLog;

    public BlockingRetryListener(CommandProcessor processor, ErrorLog errorLog) {
        this.processor = processor;
        this.errorLog = errorLog;
    }

    @KafkaListener(
            id = "errors-blocking",
            groupId = "lab-errors-blocking",
            topics = "${kafka-lab.topics.errors-blocking.name}",
            containerFactory = "blockingRetryFactory")
    public void onCommand(ConsumerRecord<String, String> record) {
        processor.process(FLOW, record.topic(), record.value());
    }

    /** DLT monitor: in real life → alert, dashboard, ticket. Replay is done separately by DltReplayer. */
    @KafkaListener(
            id = "errors-blocking-dlt-monitor",
            groupId = "lab-errors-dlt-monitor",
            topics = "${kafka-lab.topics.errors-blocking.name}" + ErrorsConfig.DLT_SUFFIX)
    public void onDlt(ConsumerRecord<String, String> record) {
        errorLog.dlt(FLOW, record);
        errorLog.event(FLOW, Command.parse(record.value()).id(), "DLT_RECEIVED", record.topic(), 0,
                "via DeadLetterPublishingRecoverer (see GET /kafka/errors/dlt for the exception headers)");
    }
}
