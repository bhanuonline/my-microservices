package com.example.kafkalab.testing;

import com.example.kafkalab.config.KafkaLabProperties;
import com.example.kafkalab.config.KafkaLabProperties.TopicSpec;

/**
 * Builds {@link KafkaLabProperties} by hand for plain unit tests (no Spring context, no Mockito).
 * Topic names match application.yml so assertions read like production.
 */
public final class LabTestProperties {

    private LabTestProperties() {
    }

    public static KafkaLabProperties defaults() {
        return new KafkaLabProperties(new KafkaLabProperties.Topics(
                t("lab.basic.messages"), t("lab.producer.orders"), t("lab.producer.bench"),
                t("lab.consumer.events"), t("lab.serde.orders"), t("lab.serde.payments"),
                t("lab.errors.blocking"), t("lab.errors.nonblocking"), t("lab.errors.wallet"),
                t("lab.tx.events"), t("lab.tx.orders"), t("lab.tx.invoices"), t("lab.tx.semantics")),
                new KafkaLabProperties.Consumer("kafka-lab-basic", 1, "kafka-lab-producer", 1, null));
    }

    private static TopicSpec t(String name) {
        return new TopicSpec(name, 3, (short) 1, 604_800_000L);
    }
}
