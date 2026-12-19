package com.example.kafkalab.tx;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Two pairs of observers, identical except for {@code isolation.level}:
 *
 * <ul>
 *   <li>{@code read_uncommitted} (client default): sees every record as soon as it is written —
 *       including records of transactions that are still open or were ABORTED.</li>
 *   <li>{@code read_committed}: only sees records of committed transactions (and non-transactional
 *       records). It cannot read past the Last Stable Offset (LSO) = first offset of the oldest
 *       still-open transaction, so an open transaction delays everything behind it.</li>
 * </ul>
 */
@Component
public class IsolationObservers {

    public static final String EVENTS_COMMITTED = "events/read_committed";
    public static final String EVENTS_UNCOMMITTED = "events/read_uncommitted";
    public static final String INVOICES_COMMITTED = "invoices/read_committed";
    public static final String INVOICES_UNCOMMITTED = "invoices/read_uncommitted";

    private final TxLog txLog;

    public IsolationObservers(TxLog txLog) {
        this.txLog = txLog;
    }

    @KafkaListener(id = "tx-events-committed", groupId = "lab-tx-events-committed",
            topics = "${kafka-lab.topics.tx-events.name}", properties = "isolation.level=read_committed")
    public void eventsCommitted(ConsumerRecord<String, String> r) {
        txLog.seen(EVENTS_COMMITTED, r);
    }

    @KafkaListener(id = "tx-events-uncommitted", groupId = "lab-tx-events-uncommitted",
            topics = "${kafka-lab.topics.tx-events.name}", properties = "isolation.level=read_uncommitted")
    public void eventsUncommitted(ConsumerRecord<String, String> r) {
        txLog.seen(EVENTS_UNCOMMITTED, r);
    }

    @KafkaListener(id = "tx-invoices-committed", groupId = "lab-tx-invoices-committed",
            topics = "${kafka-lab.topics.tx-invoices.name}", properties = "isolation.level=read_committed")
    public void invoicesCommitted(ConsumerRecord<String, String> r) {
        txLog.seen(INVOICES_COMMITTED, r);
    }

    @KafkaListener(id = "tx-invoices-uncommitted", groupId = "lab-tx-invoices-uncommitted",
            topics = "${kafka-lab.topics.tx-invoices.name}", properties = "isolation.level=read_uncommitted")
    public void invoicesUncommitted(ConsumerRecord<String, String> r) {
        txLog.seen(INVOICES_UNCOMMITTED, r);
    }
}
