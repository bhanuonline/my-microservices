package com.example.kafkalab.ops;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.DescribeClusterOptions;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.apache.kafka.streams.KafkaStreams;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;
import org.springframework.kafka.listener.MessageListenerContainer;

/**
 * Three health contributors (name = bean name minus "HealthIndicator"):
 *
 * <ul>
 *   <li>{@code kafkaCluster} — can we reach the cluster? (describeCluster, 3 s timeout)</li>
 *   <li>{@code kafkaListeners} — DOWN only if a container stopped ABNORMALLY
 *       ({@code isInExpectedState()==false}: fatal error, auth failure). Containers stopped on purpose
 *       (Phase 3 stop endpoint, autoStartup=false) are fine.</li>
 *   <li>{@code kafkaStreams} — RUNNING/REBALANCING = UP; ERROR/NOT_RUNNING = DOWN.</li>
 * </ul>
 *
 * Wiring in application.yml: readiness group = readinessState + kafkaCluster + kafkaStreams; liveness
 * excludes them (a broker outage is not fixed by restarting this pod — it would just restart-loop).
 * Lag is NOT a health check: alert on the metric instead.
 */
@Configuration
public class KafkaHealthIndicators {

    @Bean
    public HealthIndicator kafkaClusterHealthIndicator(Admin opsAdmin) {
        return () -> {
            try {
                DescribeClusterResult r = opsAdmin.describeCluster(new DescribeClusterOptions().timeoutMs(3_000));
                String clusterId = r.clusterId().get(3, TimeUnit.SECONDS);
                int brokers = r.nodes().get(3, TimeUnit.SECONDS).size();
                var controller = r.controller().get(3, TimeUnit.SECONDS);
                return Health.up()
                        .withDetail("clusterId", clusterId)
                        .withDetail("brokers", brokers)
                        .withDetail("controller", controller == null ? null : controller.id())
                        .build();
            } catch (Exception e) {
                return Health.down(e).build();
            }
        };
    }

    @Bean
    public HealthIndicator kafkaListenersHealthIndicator(KafkaListenerEndpointRegistry registry) {
        return () -> {
            List<String> running = new ArrayList<>();
            List<String> stopped = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            for (MessageListenerContainer c : registry.getAllListenerContainers()) {
                String id = c.getListenerId();
                if (!c.isInExpectedState()) {
                    failed.add(id);
                } else if (c.isRunning()) {
                    running.add(id);
                } else {
                    stopped.add(id);
                }
            }
            Health.Builder b = failed.isEmpty() ? Health.up() : Health.down();
            return b.withDetail("running", running.size())
                    .withDetail("stoppedOnPurpose", stopped)
                    .withDetail("failed", failed)
                    .build();
        };
    }

    @Bean
    public HealthIndicator kafkaStreamsHealthIndicator(StreamsBuilderFactoryBean factoryBean) {
        return () -> {
            KafkaStreams streams = factoryBean.getKafkaStreams();
            if (streams == null) {
                return Health.unknown().withDetail("state", "not created").build();
            }
            KafkaStreams.State state = streams.state();
            Health.Builder b = switch (state) {
                case RUNNING, REBALANCING -> Health.up();
                case CREATED -> Health.unknown();
                default -> Health.down();           // PENDING_ERROR, ERROR, PENDING_SHUTDOWN, NOT_RUNNING
            };
            return b.withDetail("state", state.toString())
                    .withDetail("threads", streams.metadataForLocalThreads().size())
                    .build();
        };
    }
}
