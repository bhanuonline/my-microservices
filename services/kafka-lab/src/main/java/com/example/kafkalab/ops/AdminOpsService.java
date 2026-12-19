package com.example.kafkalab.ops;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.ConsumerGroupDescription;
import org.apache.kafka.clients.admin.ConsumerGroupListing;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.apache.kafka.clients.admin.ListConsumerGroupOffsetsSpec;
import org.apache.kafka.clients.admin.ListOffsetsResult;
import org.apache.kafka.clients.admin.ListTopicsOptions;
import org.apache.kafka.clients.admin.NewPartitions;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.admin.RecordsToDelete;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.ConsumerGroupState;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.Node;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.TopicPartitionInfo;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.errors.GroupIdNotFoundException;
import org.apache.kafka.common.errors.GroupNotEmptyException;
import org.apache.kafka.common.errors.InvalidConfigurationException;
import org.apache.kafka.common.errors.InvalidPartitionsException;
import org.apache.kafka.common.errors.InvalidReplicationFactorException;
import org.apache.kafka.common.errors.InvalidRequestException;
import org.apache.kafka.common.errors.TopicExistsException;
import org.apache.kafka.common.errors.UnknownMemberIdException;
import org.apache.kafka.common.errors.UnknownTopicOrPartitionException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Everything {@code kafka-topics.sh}, {@code kafka-configs.sh}, {@code kafka-consumer-groups.sh} and
 * {@code kafka-delete-records.sh} do — via the Java {@link Admin} API.
 *
 * <p>Guard rails (this is a shared broker): topics can only be created/deleted/truncated under
 * {@value #OPS_PREFIX}, altered under {@value #LAB_PREFIX}; groups can only be reset/deleted under
 * {@value #GROUP_PREFIX}. Kafka errors map to HTTP: unknown → 404, exists / not-empty group → 409,
 * invalid → 400, timeout → 503.
 */
@Service
public class AdminOpsService {

    static final String OPS_PREFIX = "lab.ops.";
    static final String LAB_PREFIX = "lab.";
    static final String GROUP_PREFIX = "lab-";
    private static final long TIMEOUT_S = 10;

    private final Admin admin;

    public AdminOpsService(Admin admin) {
        this.admin = admin;
    }

    // ── cluster ─────────────────────────────────────────────────────────
    public Map<String, Object> cluster() {
        DescribeClusterResult r = admin.describeCluster();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("clusterId", call(r.clusterId()));
        out.put("controller", node(call(r.controller())));
        out.put("brokers", call(r.nodes()).stream().map(AdminOpsService::node).toList());
        return out;
    }

    /** Broker configs, e.g. filter=retention or filter=replication. */
    public Map<String, String> brokerConfigs(int brokerId, String filter) {
        ConfigResource res = new ConfigResource(ConfigResource.Type.BROKER, Integer.toString(brokerId));
        Config cfg = call(admin.describeConfigs(List.of(res)).all()).get(res);
        return cfg.entries().stream()
                .filter(e -> filter == null || e.name().contains(filter))
                .filter(e -> !e.isSensitive())
                .collect(Collectors.toMap(ConfigEntry::name, e -> String.valueOf(e.value()), (a, b) -> a, TreeMap::new));
    }

    // ── topics ──────────────────────────────────────────────────────────
    public Set<String> topics(boolean includeInternal) {
        return new java.util.TreeSet<>(call(admin.listTopics(new ListTopicsOptions().listInternal(includeInternal)).names()));
    }

    public Map<String, Object> describeTopic(String topic) {
        TopicDescription d = call(admin.describeTopics(List.of(topic)).allTopicNames()).get(topic);
        Map<TopicPartition, Long> begin = offsets(partitions(d), OffsetSpec.earliest());
        Map<TopicPartition, Long> end = offsets(partitions(d), OffsetSpec.latest());

        List<Map<String, Object>> parts = new ArrayList<>();
        for (TopicPartitionInfo p : d.partitions()) {
            TopicPartition tp = new TopicPartition(topic, p.partition());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("partition", p.partition());
            m.put("leader", p.leader() == null ? null : p.leader().id());     // null = offline partition!
            m.put("replicas", p.replicas().stream().map(Node::id).toList());
            m.put("isr", p.isr().stream().map(Node::id).toList());
            m.put("underReplicated", p.isr().size() < p.replicas().size());
            m.put("beginningOffset", begin.get(tp));
            m.put("endOffset", end.get(tp));
            m.put("records", end.get(tp) - begin.get(tp));               // upper bound (compaction, tx markers)
            parts.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("topic", topic);
        out.put("internal", d.isInternal());
        out.put("topicId", d.topicId().toString());
        out.put("partitions", parts);
        out.put("configOverrides", topicConfigs(topic, false));
        return out;
    }

    /** Only values that differ from the broker default (source ≠ DEFAULT_CONFIG) unless all=true. */
    public Map<String, String> topicConfigs(String topic, boolean all) {
        ConfigResource res = new ConfigResource(ConfigResource.Type.TOPIC, topic);
        Config cfg = call(admin.describeConfigs(List.of(res)).all()).get(res);
        return cfg.entries().stream()
                .filter(e -> all || e.source() == ConfigEntry.ConfigSource.DYNAMIC_TOPIC_CONFIG)
                .collect(Collectors.toMap(ConfigEntry::name, e -> String.valueOf(e.value()), (a, b) -> a, TreeMap::new));
    }

    public Map<String, Object> createTopic(String name, int partitions, short replicationFactor, Map<String, String> configs) {
        requirePrefix(name, OPS_PREFIX, "create");
        NewTopic t = new NewTopic(name, partitions, replicationFactor).configs(configs == null ? Map.of() : configs);
        call(admin.createTopics(List.of(t)).all());
        return awaitMetadata(name, partitions);
    }

    public void deleteTopic(String name) {
        requirePrefix(name, OPS_PREFIX, "delete");
        call(admin.deleteTopics(List.of(name)).all());   // async on the broker: may still be listed briefly
    }

    /**
     * Partitions can only GROW. Existing data stays where it is, but hash(key) % n changes → new records
     * of an existing key may go to a different partition: per-key ordering breaks across the change.
     */
    public Map<String, Object> increasePartitions(String topic, int totalCount) {
        requirePrefix(topic, LAB_PREFIX, "repartition");
        call(admin.createPartitions(Map.of(topic, NewPartitions.increaseTo(totalCount))).all());
        return awaitMetadata(topic, totalCount);
    }

    /** value == null → DELETE the override (revert to the broker default). Dynamic, no restart. */
    public Map<String, String> alterTopicConfig(String topic, String key, String value) {
        requirePrefix(topic, LAB_PREFIX, "alter");
        ConfigResource res = new ConfigResource(ConfigResource.Type.TOPIC, topic);
        AlterConfigOp op = value == null
                ? new AlterConfigOp(new ConfigEntry(key, null), AlterConfigOp.OpType.DELETE)
                : new AlterConfigOp(new ConfigEntry(key, value), AlterConfigOp.OpType.SET);
        call(admin.incrementalAlterConfigs(Map.of(res, List.of(op))).all());
        return topicConfigs(topic, false);
    }

    /** Moves the log start offset: everything before {@code beforeOffset} becomes unreadable (GDPR, bad data). */
    public Map<String, Object> deleteRecords(String topic, int partition, long beforeOffset) {
        requirePrefix(topic, OPS_PREFIX, "truncate");
        TopicPartition tp = new TopicPartition(topic, partition);
        long lowWatermark = call(admin.deleteRecords(Map.of(tp, RecordsToDelete.beforeOffset(beforeOffset)))
                .lowWatermarks().get(tp)).lowWatermark();
        return Map.of("topic", topic, "partition", partition, "newBeginningOffset", lowWatermark);
    }

    /** "Which offset was current at time T?" — the basis of replay-from-timestamp. */
    public Map<Integer, Long> offsetsForTimestamp(String topic, long timestampMs) {
        TopicDescription d = call(admin.describeTopics(List.of(topic)).allTopicNames()).get(topic);
        Map<TopicPartition, Long> at = offsets(partitions(d), OffsetSpec.forTimestamp(timestampMs));
        Map<TopicPartition, Long> end = offsets(partitions(d), OffsetSpec.latest());
        Map<Integer, Long> out = new TreeMap<>();
        // -1 = no record at/after T in that partition → the end offset
        at.forEach((tp, o) -> out.put(tp.partition(), o < 0 ? end.get(tp) : o));
        return out;
    }

    // ── consumer groups ─────────────────────────────────────────────────
    public List<Map<String, Object>> groups() {
        Collection<ConsumerGroupListing> listings = call(admin.listConsumerGroups().all());
        return listings.stream()
                .sorted(Comparator.comparing(ConsumerGroupListing::groupId))
                .map(g -> Map.<String, Object>of("groupId", g.groupId(),
                        "state", g.state().map(ConsumerGroupState::toString).orElse("?"),
                        "simple", g.isSimpleConsumerGroup()))
                .toList();
    }

    public Map<String, Object> describeGroup(String groupId) {
        ConsumerGroupDescription d = call(admin.describeConsumerGroups(List.of(groupId)).all()).get(groupId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("groupId", d.groupId());
        out.put("state", d.state().toString());
        out.put("coordinator", node(d.coordinator()));
        out.put("assignor", d.partitionAssignor());
        out.put("members", d.members().stream().map(m -> {
            Map<String, Object> mm = new LinkedHashMap<>();
            mm.put("memberId", m.consumerId());
            mm.put("groupInstanceId", m.groupInstanceId().orElse(null));   // static membership
            mm.put("clientId", m.clientId());
            mm.put("host", m.host());
            mm.put("assignment", m.assignment().topicPartitions().stream().map(TopicPartition::toString).sorted().toList());
            return mm;
        }).toList());
        out.put("lag", lag(groupId));
        return out;
    }

    /** Lag for ONE group. */
    public List<LagRow> lag(String groupId) {
        return lag(List.of(groupId));
    }

    /**
     * Lag for many groups with 2 round trips: one batched listConsumerGroupOffsets (all groups) and one
     * batched listOffsets (all partitions). lag = log-end offset − committed offset.
     * (For read_committed consumers the right "end" is the LSO: OffsetSpec.latest() + IsolationLevel option.)
     */
    public List<LagRow> lag(Collection<String> groupIds) {
        if (groupIds.isEmpty()) {
            return List.of();
        }
        Map<String, ListConsumerGroupOffsetsSpec> specs = new HashMap<>();
        groupIds.forEach(g -> specs.put(g, new ListConsumerGroupOffsetsSpec()));
        Map<String, Map<TopicPartition, OffsetAndMetadata>> committed = call(admin.listConsumerGroupOffsets(specs).all());

        Set<TopicPartition> tps = committed.values().stream()
                .flatMap(m -> m.keySet().stream()).collect(Collectors.toSet());
        Map<TopicPartition, Long> end = offsets(tps, OffsetSpec.latest());

        List<LagRow> rows = new ArrayList<>();
        committed.forEach((group, offsets) -> offsets.forEach((tp, om) -> {
            if (om != null && end.containsKey(tp)) {
                rows.add(new LagRow(group, tp.topic(), tp.partition(), om.offset(), end.get(tp),
                        Math.max(0, end.get(tp) - om.offset())));
            }
        }));
        rows.sort(Comparator.comparing(LagRow::group).thenComparing(LagRow::topic).thenComparingInt(LagRow::partition));
        return rows;
    }

    /**
     * {@code kafka-consumer-groups --reset-offsets}: only allowed when the group has NO active members
     * (the broker rejects it otherwise — live consumers would overwrite the new offsets on their next commit).
     * to = earliest | latest | timestamp (value = epoch ms) | offset (value = absolute offset)
     */
    public Map<String, Object> resetOffsets(String groupId, String topic, String to, Long value) {
        requireGroupPrefix(groupId);
        ConsumerGroupDescription d = call(admin.describeConsumerGroups(List.of(groupId)).all()).get(groupId);
        if (!d.members().isEmpty()) {
            throw new IllegalStateException("group " + groupId + " has " + d.members().size()
                    + " active member(s) (state " + d.state() + ") — stop the consumers first");
        }
        TopicDescription td = call(admin.describeTopics(List.of(topic)).allTopicNames()).get(topic);
        Set<TopicPartition> tps = partitions(td);
        Map<TopicPartition, Long> target = switch (to) {
            case "earliest" -> offsets(tps, OffsetSpec.earliest());
            case "latest" -> offsets(tps, OffsetSpec.latest());
            case "timestamp" -> {
                long ts = requireValue(value, to);
                Map<TopicPartition, Long> at = offsets(tps, OffsetSpec.forTimestamp(ts));
                Map<TopicPartition, Long> end = offsets(tps, OffsetSpec.latest());
                Map<TopicPartition, Long> m = new HashMap<>();
                at.forEach((tp, o) -> m.put(tp, o < 0 ? end.get(tp) : o));
                yield m;
            }
            case "offset" -> {
                long o = requireValue(value, to);
                Map<TopicPartition, Long> m = new HashMap<>();
                tps.forEach(tp -> m.put(tp, o));
                yield m;
            }
            default -> throw new IllegalArgumentException("to must be earliest | latest | timestamp | offset");
        };
        Map<TopicPartition, OffsetAndMetadata> newOffsets = new HashMap<>();
        target.forEach((tp, o) -> newOffsets.put(tp, new OffsetAndMetadata(o)));
        call(admin.alterConsumerGroupOffsets(groupId, newOffsets).all());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("groupId", groupId);
        out.put("topic", topic);
        out.put("to", to);
        out.put("lag", lag(groupId).stream().filter(r -> r.topic().equals(topic)).toList());
        return out;
    }

    public void deleteGroup(String groupId) {
        requireGroupPrefix(groupId);
        call(admin.deleteConsumerGroups(List.of(groupId)).all());
    }

    // ── helpers ─────────────────────────────────────────────────────────

    /**
     * createTopics/createPartitions complete when the CONTROLLER accepted the change; the broker answering the
     * next metadata request may not know yet (UnknownTopicOrPartition / old partition count for a moment).
     * Same reason scripts that create-then-produce sometimes fail — wait for metadata to converge.
     */
    private Map<String, Object> awaitMetadata(String topic, int expectedPartitions) {
        ResponseStatusException last = null;
        for (int attempt = 0; attempt < 50; attempt++) {
            try {
                Map<String, Object> d = describeTopic(topic);
                if (((List<?>) d.get("partitions")).size() == expectedPartitions) {
                    return d;
                }
            } catch (ResponseStatusException e) {
                if (e.getStatusCode() != HttpStatus.NOT_FOUND) {
                    throw e;
                }
                last = e;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw last != null ? last : new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "metadata for " + topic + " did not converge to " + expectedPartitions + " partitions");
    }
    private Map<TopicPartition, Long> offsets(Collection<TopicPartition> tps, OffsetSpec spec) {
        if (tps.isEmpty()) {
            return Map.of();
        }
        Map<TopicPartition, OffsetSpec> req = new HashMap<>();
        tps.forEach(tp -> req.put(tp, spec));
        ListOffsetsResult result = admin.listOffsets(req);
        Map<TopicPartition, Long> out = new HashMap<>();
        for (TopicPartition tp : tps) {
            try {
                out.put(tp, result.partitionResult(tp).get(TIMEOUT_S, TimeUnit.SECONDS).offset());
            } catch (ExecutionException e) {
                // e.g. a group still has offsets for a deleted topic → skip that partition, keep the rest
                if (!(e.getCause() instanceof UnknownTopicOrPartitionException)) {
                    throw translate(e.getCause());
                }
            } catch (Exception e) {
                throw translate(e);
            }
        }
        return out;
    }

    private static Set<TopicPartition> partitions(TopicDescription d) {
        return d.partitions().stream().map(p -> new TopicPartition(d.name(), p.partition())).collect(Collectors.toSet());
    }

    /** Admin results are KafkaFutures: block with a timeout and translate the real cause. */
    static <T> T call(KafkaFuture<T> future) {
        try {
            return future.get(TIMEOUT_S, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "interrupted");
        } catch (ExecutionException e) {
            throw translate(e.getCause());
        } catch (java.util.concurrent.TimeoutException e) {
            throw translate(e);
        }
    }

    private static ResponseStatusException translate(Throwable t) {
        if (t instanceof ResponseStatusException rse) {
            return rse;
        }
        HttpStatus status;
        if (t instanceof UnknownTopicOrPartitionException || t instanceof GroupIdNotFoundException) {
            status = HttpStatus.NOT_FOUND;
        } else if (t instanceof TopicExistsException || t instanceof GroupNotEmptyException
                || t instanceof UnknownMemberIdException) {
            status = HttpStatus.CONFLICT;
        } else if (t instanceof InvalidPartitionsException || t instanceof InvalidReplicationFactorException
                || t instanceof InvalidConfigurationException || t instanceof InvalidRequestException
                || t instanceof org.apache.kafka.common.errors.InvalidTopicException
                || t instanceof org.apache.kafka.common.errors.OffsetOutOfRangeException) {
            status = HttpStatus.BAD_REQUEST;
        } else if (t instanceof java.util.concurrent.TimeoutException
                || t instanceof org.apache.kafka.common.errors.TimeoutException) {
            status = HttpStatus.SERVICE_UNAVAILABLE;
        } else {
            status = HttpStatus.BAD_GATEWAY;
        }
        // No cause attached on purpose: Spring MVC matches @ExceptionHandlers against the CAUSE chain too,
        // and GlobalErrorHandler's KafkaException handler (→ 503) would win over this status.
        return new ResponseStatusException(status, t.getClass().getSimpleName() + ": " + t.getMessage());
    }

    private static Map<String, Object> node(Node n) {
        if (n == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.id());
        m.put("host", n.host() + ":" + n.port());
        m.put("rack", n.rack());
        return m;
    }

    private static void requirePrefix(String topic, String prefix, String action) {
        if (topic == null || !topic.startsWith(prefix)) {
            throw new IllegalArgumentException("lab guard rail: may only " + action + " topics starting with '" + prefix + "'");
        }
    }

    private static void requireGroupPrefix(String groupId) {
        if (groupId == null || !groupId.startsWith(GROUP_PREFIX)) {
            throw new IllegalArgumentException("lab guard rail: may only modify groups starting with '" + GROUP_PREFIX + "'");
        }
    }

    private static long requireValue(Long value, String to) {
        if (value == null) {
            throw new IllegalArgumentException("to=" + to + " needs value");
        }
        return value;
    }

    public record LagRow(String group, String topic, int partition, long committed, long endOffset, long lag) {
    }
}
