package com.example.kafkalab.consumer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Phase 3 endpoints — consumer deep dive. All five listeners read {@code lab.consumer.events}.
 *
 * <pre>
 * POST   /kafka/consumer/produce                     {"count":30,"keyCount":6}  or  {"values":["a","nack-me","ignore-me"]}
 * GET    /kafka/consumer/log[/{listenerId}]           DELETE /log to clear
 * GET    /kafka/consumer/listeners                    running / paused / assignments per thread
 * POST   /kafka/consumer/listeners/{id}/{pause|resume|stop|start}
 * POST   /kafka/consumer/group-demo/scale?concurrency=4
 * POST   /kafka/consumer/group-demo/seek?to=beginning|end|offset|timestamp&value=...
 * GET    /kafka/consumer/rebalances                   DELETE to clear
 * GET    /kafka/consumer/groups/{groupId}/lag
 * POST   /kafka/consumer/offset-reset-demo?policy=earliest|latest|none
 * </pre>
 */
@RestController
@RequestMapping("/kafka/consumer")
public class ConsumerLabController {

    private final KafkaTemplate<String, String> template;
    private final String topic;
    private final ConsumptionLog consumptionLog;
    private final RebalanceLog rebalanceLog;
    private final ListenerControlService control;
    private final OffsetInspector offsets;

    public ConsumerLabController(KafkaTemplate<String, String> template, KafkaLabProperties props,
                                 ConsumptionLog consumptionLog, RebalanceLog rebalanceLog,
                                 ListenerControlService control, OffsetInspector offsets) {
        this.template = template;
        this.topic = props.topics().consumerEvents().name();
        this.consumptionLog = consumptionLog;
        this.rebalanceLog = rebalanceLog;
        this.control = control;
        this.offsets = offsets;
    }

    /** Sends {@code values} if given, else {@code count} records "event-1..n"; keys cycle over keyCount keys. */
    @PostMapping("/produce")
    public Map<String, Object> produce(@RequestBody(required = false) ProduceRequest req) {
        ProduceRequest r = req == null ? new ProduceRequest(null, null, null) : req;
        List<String> values = r.values();
        if (values == null || values.isEmpty()) {
            int count = r.count() == null ? 30 : r.count();
            if (count < 1 || count > 10_000) {
                throw new IllegalArgumentException("count: 1..10000");
            }
            values = new ArrayList<>(count);
            for (int i = 1; i <= count; i++) {
                values.add("event-" + i);
            }
        }
        int keyCount = r.keyCount() == null ? 6 : Math.max(1, r.keyCount());
        List<CompletableFuture<?>> futures = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            futures.add(template.send(topic, "key-" + (i % keyCount), values.get(i)));
        }
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        return Map.of("topic", topic, "sent", values.size());
    }

    @GetMapping("/log")
    public List<ConsumptionLog.Summary> log() {
        return consumptionLog.all();
    }

    @GetMapping("/log/{listenerId}")
    public ConsumptionLog.Summary log(@PathVariable String listenerId) {
        return consumptionLog.summary(listenerId);
    }

    @DeleteMapping("/log")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearLog() {
        consumptionLog.clear();
    }

    @GetMapping("/listeners")
    public List<ListenerControlService.ListenerInfo> listeners() {
        return control.list();
    }

    @PostMapping("/listeners/{id}/{action}")
    public ListenerControlService.ListenerInfo control(@PathVariable String id, @PathVariable String action) {
        ListenerControlService.Action a;
        try {
            a = ListenerControlService.Action.valueOf(action.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("action must be pause | resume | stop | start");
        }
        return control.control(id, a);
    }

    @PostMapping("/group-demo/scale")
    public ListenerControlService.ListenerInfo scale(@RequestParam int concurrency) {
        if (concurrency < 1 || concurrency > 10) {
            throw new IllegalArgumentException("concurrency: 1..10");
        }
        return control.scaleGroupDemo(concurrency);
    }

    @PostMapping("/group-demo/seek")
    public ListenerControlService.SeekResult seek(@RequestParam String to, @RequestParam(required = false) Long value) {
        return control.seekGroupDemo(to, value);
    }

    @GetMapping("/rebalances")
    public List<RebalanceLog.Event> rebalances() {
        return rebalanceLog.events();
    }

    @DeleteMapping("/rebalances")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearRebalances() {
        rebalanceLog.clear();
    }

    @GetMapping("/groups/{groupId}/lag")
    public OffsetInspector.GroupLag lag(@PathVariable String groupId) throws Exception {
        return offsets.lag(groupId);
    }

    @PostMapping("/offset-reset-demo")
    public OffsetInspector.ResetDemo offsetResetDemo(@RequestParam(defaultValue = "earliest") String policy) {
        return offsets.offsetResetDemo(policy);
    }

    public record ProduceRequest(Integer count, Integer keyCount, List<String> values) {
    }
}
