package com.example.kafkalab.ops;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.kafkalab.ops.AdminOpsService.LagRow;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;

/**
 * Publishes consumer lag as a metric: {@code kafka_lab_consumer_lag{group,topic}} (summed over partitions).
 *
 * <p>Why compute it here when consumers already expose {@code records-lag-max}? The client metric only
 * exists while the consumer is RUNNING — a dead or stuck consumer reports nothing, which is exactly when
 * lag matters. Measuring from the outside (committed offsets via Admin) also covers groups of other apps.
 * In production this is usually a dedicated exporter (Burrow, kafka-exporter — already in
 * observability/prometheus.yml — or Kafka-UI / Confluent Control Center).
 */
@Component
public class ConsumerLagMonitor {

    private static final Logger log = LoggerFactory.getLogger(ConsumerLagMonitor.class);

    private final AdminOpsService ops;
    private final MultiGauge lagGauge;
    private volatile Snapshot last = new Snapshot(null, List.of(), null);

    public ConsumerLagMonitor(AdminOpsService ops, MeterRegistry registry) {
        this.ops = ops;
        this.lagGauge = MultiGauge.builder("kafka.lab.consumer.lag")
                .description("Committed-offset lag per group and topic (sum over partitions)")
                .baseUnit("records")
                .register(registry);
    }

    @Scheduled(initialDelay = 5_000, fixedDelayString = "${kafka-lab.ops.lag-refresh-ms}")
    public void scheduledRefresh() {
        try {
            refresh();
        } catch (RuntimeException e) {
            // broker down / shutting down: keep the last values, record the error, don't spam stack traces
            last = new Snapshot(last.at(), last.rows(), e.getMessage());
            log.debug("lag refresh failed: {}", e.getMessage());
        }
    }

    public Snapshot refresh() {
        List<String> groups = ops.groups().stream().map(g -> (String) g.get("groupId")).toList();
        List<LagRow> rows = ops.lag(groups);
        Map<List<String>, Long> perGroupTopic = rows.stream().collect(Collectors.groupingBy(
                r -> List.of(r.group(), r.topic()), Collectors.summingLong(LagRow::lag)));
        lagGauge.register(perGroupTopic.entrySet().stream()
                .<MultiGauge.Row<?>>map(e -> MultiGauge.Row.of(
                        Tags.of("group", e.getKey().get(0), "topic", e.getKey().get(1)), e.getValue()))
                .toList(), true);   // overwrite = drop rows for groups/topics that disappeared
        last = new Snapshot(Instant.now(), rows, null);
        return last;
    }

    public Snapshot last() {
        return last;
    }

    @io.swagger.v3.oas.annotations.media.Schema(name = "LagSnapshot")   // unique OpenAPI name (simple names clash across packages)
    public record Snapshot(Instant at, List<LagRow> rows, String lastError) {
    }
}
