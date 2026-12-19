package com.example.kafkalab.tx;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Two consume-process-produce pipelines on the same input ({@code lab.tx.orders}), each in its own
 * group, both writing invoices to {@code lab.tx.invoices}:
 *
 * <pre>
 * eos          : read_committed input, Kafka transaction around (send invoice + commit offset)
 * at-least-once: plain send + normal offset commit
 * </pre>
 *
 * An order whose value contains "fail" crashes ONCE right after the invoice was sent.
 * <ul>
 *   <li>eos: transaction aborted → that invoice is discarded (read_committed never sees it), offset not
 *       committed → order re-processed → ONE visible invoice.</li>
 *   <li>at-least-once: the invoice is already out → retry sends it again → TWO invoices.</li>
 * </ul>
 */
@Component
public class InvoicePipelines {

    private static final Logger log = LoggerFactory.getLogger(InvoicePipelines.class);

    private final KafkaTemplate<String, String> txTemplate;
    private final KafkaTemplate<String, String> plainTemplate;
    private final String invoices;
    private final Set<String> crashedOnce = ConcurrentHashMap.newKeySet();

    public InvoicePipelines(@Qualifier("txKafkaTemplate") KafkaTemplate<String, String> txTemplate,
                            KafkaTemplate<String, String> plainTemplate, // Phase 1 @Primary, non-transactional
                            KafkaLabProperties props) {
        this.txTemplate = txTemplate;
        this.plainTemplate = plainTemplate;
        this.invoices = props.topics().txInvoices().name();
    }

    @KafkaListener(id = "tx-eos-pipeline", groupId = "lab-tx-eos",
            topics = "${kafka-lab.topics.tx-orders.name}", containerFactory = "eosFactory",
            properties = "isolation.level=read_committed")
    public void eos(ConsumerRecord<String, String> order) {
        // Joins the transaction the container already started for this record.
        // join() = wait until the broker has the invoice IN ITS LOG, so the simulated crash below is a
        // true "crash after the write". (Without it the record may still sit in the producer buffer
        // and the abort simply discards it — also correct, just less visible.)
        txTemplate.send(invoices, order.key(), "INV|eos|" + order.value()).join();
        maybeCrash("eos", order);
    }

    @KafkaListener(id = "tx-alo-pipeline", groupId = "lab-tx-alo",
            topics = "${kafka-lab.topics.tx-orders.name}", containerFactory = "atLeastOnceFactory")
    public void atLeastOnce(ConsumerRecord<String, String> order) {
        plainTemplate.send(invoices, order.key(), "INV|alo|" + order.value()).join();
        maybeCrash("alo", order);
    }

    private void maybeCrash(String pipeline, ConsumerRecord<String, String> order) {
        if (order.value().contains("fail") && crashedOnce.add(pipeline + "/" + order.value())) {
            log.info("[{}] crash after sending invoice for {}", pipeline, order.value());
            throw new IllegalStateException("simulated crash after the invoice was sent");
        }
    }
}
