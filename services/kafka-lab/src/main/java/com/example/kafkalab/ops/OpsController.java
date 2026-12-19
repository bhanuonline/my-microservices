package com.example.kafkalab.ops;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.kafkalab.ops.AdminOpsService.LagRow;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Phase 9 endpoints — admin & ops. (Health/metrics themselves: /actuator/health, /actuator/prometheus.)
 *
 * <pre>
 * GET    /kafka/ops/cluster                         id, controller, brokers
 * GET    /kafka/ops/brokers/{id}/configs?filter=    broker config
 * GET    /kafka/ops/topics?internal=false
 * GET    /kafka/ops/topics/{t}                      partitions, leader/replicas/ISR, offsets, config overrides
 * POST   /kafka/ops/topics  {name,partitions,replicationFactor,configs}     (lab.ops.* only)
 * DELETE /kafka/ops/topics/{t}                                                (lab.ops.* only)
 * POST   /kafka/ops/topics/{t}/partitions?count=N   increase partition count  (lab.* only)
 * PUT    /kafka/ops/topics/{t}/configs/{key}?value= set override; DELETE → revert to default
 * POST   /kafka/ops/topics/{t}/delete-records?partition=&beforeOffset=        (lab.ops.* only)
 * GET    /kafka/ops/topics/{t}/offsets?timestamp=   offset per partition at a point in time
 * GET    /kafka/ops/groups                          all groups + state
 * GET    /kafka/ops/groups/{g}                      members, assignment, assignor, coordinator, lag
 * POST   /kafka/ops/groups/{g}/reset?topic=&to=earliest|latest|timestamp|offset&value=   (lab-* only, group empty)
 * DELETE /kafka/ops/groups/{g}
 * GET    /kafka/ops/lag?refresh=true                lag of every group (same data as the gauge)
 * GET    /kafka/ops/metrics                         Kafka-related meters + end-to-end latency
 * POST   /kafka/ops/trace?message=hi                tracing through Kafka
 * </pre>
 */
@RestController
@RequestMapping("/kafka/ops")
public class OpsController {

    private final AdminOpsService ops;
    private final ConsumerLagMonitor lagMonitor;
    private final MeterRegistry registry;
    private final TracingDemo tracing;

    public OpsController(AdminOpsService ops, ConsumerLagMonitor lagMonitor, MeterRegistry registry, TracingDemo tracing) {
        this.ops = ops;
        this.lagMonitor = lagMonitor;
        this.registry = registry;
        this.tracing = tracing;
    }

    @GetMapping("/cluster")
    public Map<String, Object> cluster() {
        return ops.cluster();
    }

    @GetMapping("/brokers/{id}/configs")
    public Map<String, String> brokerConfigs(@PathVariable int id, @RequestParam(required = false) String filter) {
        return ops.brokerConfigs(id, filter);
    }

    @GetMapping("/topics")
    public Set<String> topics(@RequestParam(defaultValue = "false") boolean internal) {
        return ops.topics(internal);
    }

    @GetMapping("/topics/{topic}")
    public Map<String, Object> topic(@PathVariable String topic) {
        return ops.describeTopic(topic);
    }

    @PostMapping("/topics")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createTopic(@RequestBody CreateTopic req) {
        return ops.createTopic(req.name(), req.partitions() == null ? 3 : req.partitions(),
                req.replicationFactor() == null ? 1 : req.replicationFactor(), req.configs());
    }

    @DeleteMapping("/topics/{topic}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTopic(@PathVariable String topic) {
        ops.deleteTopic(topic);
    }

    @PostMapping("/topics/{topic}/partitions")
    public Map<String, Object> partitions(@PathVariable String topic, @RequestParam int count) {
        return ops.increasePartitions(topic, count);
    }

    @PutMapping("/topics/{topic}/configs/{key}")
    public Map<String, String> setConfig(@PathVariable String topic, @PathVariable String key, @RequestParam String value) {
        return ops.alterTopicConfig(topic, key, value);
    }

    @DeleteMapping("/topics/{topic}/configs/{key}")
    public Map<String, String> revertConfig(@PathVariable String topic, @PathVariable String key) {
        return ops.alterTopicConfig(topic, key, null);
    }

    @PostMapping("/topics/{topic}/delete-records")
    public Map<String, Object> deleteRecords(@PathVariable String topic, @RequestParam int partition,
                                             @RequestParam long beforeOffset) {
        return ops.deleteRecords(topic, partition, beforeOffset);
    }

    @GetMapping("/topics/{topic}/offsets")
    public Map<Integer, Long> offsetsAt(@PathVariable String topic, @RequestParam long timestamp) {
        return ops.offsetsForTimestamp(topic, timestamp);
    }

    @GetMapping("/groups")
    public List<Map<String, Object>> groups() {
        return ops.groups();
    }

    @GetMapping("/groups/{group}")
    public Map<String, Object> group(@PathVariable String group) {
        return ops.describeGroup(group);
    }

    @PostMapping("/groups/{group}/reset")
    public Map<String, Object> reset(@PathVariable String group, @RequestParam String topic,
                                     @RequestParam String to, @RequestParam(required = false) Long value) {
        return ops.resetOffsets(group, topic, to, value);
    }

    @DeleteMapping("/groups/{group}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteGroup(@PathVariable String group) {
        ops.deleteGroup(group);
    }

    @GetMapping("/lag")
    public Map<String, Object> lag(@RequestParam(defaultValue = "false") boolean refresh) {
        ConsumerLagMonitor.Snapshot s = refresh ? lagMonitor.refresh() : lagMonitor.last();
        Map<String, Long> perGroup = new TreeMap<>();
        for (LagRow r : s.rows()) {
            perGroup.merge(r.group(), r.lag(), Long::sum);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("at", s.at());
        out.put("lastError", s.lastError());
        out.put("totalLagPerGroup", perGroup);
        out.put("rows", s.rows());
        return out;
    }

    /** A peek at what /actuator/prometheus exposes for Kafka. */
    @GetMapping("/metrics")
    public Map<String, Object> metrics() {
        Map<String, Integer> meterCounts = new TreeMap<>();
        for (Meter m : registry.getMeters()) {
            String name = m.getId().getName();
            if (name.startsWith("kafka.") || name.startsWith("spring.kafka.")) {
                meterCounts.merge(name.contains(".") ? family(name) : name, 1, Integer::sum);
            }
        }
        Map<String, Object> e2e = new TreeMap<>();
        for (Timer t : registry.find("kafka.lab.e2e.latency").timers()) {
            e2e.put(t.getId().getTag("topic"), Map.of(
                    "count", t.count(),
                    "meanMs", Math.round(t.mean(TimeUnit.MILLISECONDS)),
                    "maxMs", Math.round(t.max(TimeUnit.MILLISECONDS))));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("meterFamilies", meterCounts);
        out.put("endToEndLatencyByTopic", e2e);
        out.put("templateSends", registry.find("spring.kafka.template").timers().stream().mapToLong(Timer::count).sum());
        out.put("listenerInvocations", registry.find("spring.kafka.listener").timers().stream().mapToLong(Timer::count).sum());
        return out;
    }

    @PostMapping("/trace")
    public TracingDemo.Result trace(@RequestParam(defaultValue = "hello") String message) throws Exception {
        return tracing.trace(message);
    }

    /** kafka.consumer.fetch.manager.records.lag.max → kafka.consumer.fetch.manager.* */
    private static String family(String name) {
        String[] p = name.split("\\.");
        return p.length <= 3 ? name : String.join(".", p[0], p[1], p[2]) + ".*";
    }

    public record CreateTopic(String name, Integer partitions, Short replicationFactor, Map<String, String> configs) {
    }
}
