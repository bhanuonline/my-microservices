package com.example.kafkalab.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Typed view of the {@code kafka-lab.*} block in application.yml.
 * Each later phase adds its own topic here.
 */
@Validated
@ConfigurationProperties(prefix = "kafka-lab")
public record KafkaLabProperties(@Valid @NotNull Topics topics, @Valid @NotNull Consumer consumer) {

    /**
     * @param basic          Phase 1
     * @param producerOrders Phase 2: custom partitioner + headers + interceptor
     * @param producerBench  Phase 2: throughput benchmark (acks, batching, compression)
     * @param consumerEvents Phase 3: one topic, five consumer groups (ack modes, batch, filter, seek, pinned)
     * @param serdeOrders    Phase 4: JSON, several types, type id in a HEADER (@KafkaHandler per type)
     * @param serdePayments  Phase 4: JSON, several types, type id INSIDE the payload (@JsonTypeInfo)
     * @param errorsBlocking    Phase 5: DefaultErrorHandler retries in place + .DLT
     * @param errorsNonblocking Phase 5: @RetryableTopic retry topics + -dlt
     * @param errorsWallet      Phase 5: idempotent consumer
     * @param txEvents     Phase 6: transactional producer, read_committed vs read_uncommitted
     * @param txOrders     Phase 6: input of the consume-process-produce pipelines
     * @param txInvoices   Phase 6: output of the pipelines (EOS vs at-least-once)
     * @param txSemantics  Phase 6: single-partition topic for the at-most/at-least-once simulation
     */
    public record Topics(@Valid @NotNull TopicSpec basic,
                         @Valid @NotNull TopicSpec producerOrders,
                         @Valid @NotNull TopicSpec producerBench,
                         @Valid @NotNull TopicSpec consumerEvents,
                         @Valid @NotNull TopicSpec serdeOrders,
                         @Valid @NotNull TopicSpec serdePayments,
                         @Valid @NotNull TopicSpec errorsBlocking,
                         @Valid @NotNull TopicSpec errorsNonblocking,
                         @Valid @NotNull TopicSpec errorsWallet,
                         @Valid @NotNull TopicSpec txEvents,
                         @Valid @NotNull TopicSpec txOrders,
                         @Valid @NotNull TopicSpec txInvoices,
                         @Valid @NotNull TopicSpec txSemantics) {
    }

    /**
     * @param partitions  unit of parallelism and ordering (order is only guaranteed within a partition)
     * @param replicas    copies of each partition across brokers (replication factor)
     * @param retentionMs how long records are kept, regardless of whether they were consumed
     */
    public record TopicSpec(@NotBlank String name, @Min(1) int partitions, @Min(1) short replicas, @Min(1) long retentionMs) {
    }

    /**
     * @param groupDemoConcurrency threads of the Phase 3 "group-demo" listener (changeable at runtime via /scale)
     * @param groupInstanceId      optional static membership id for "group-demo"; blank = dynamic membership
     */
    public record Consumer(@NotBlank String basicGroup, @Min(1) int concurrency, @NotBlank String producerGroup,
                           @Min(1) int groupDemoConcurrency, String groupInstanceId) {
    }
}
