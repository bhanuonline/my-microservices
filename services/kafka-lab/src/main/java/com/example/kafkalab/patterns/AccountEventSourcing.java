package com.example.kafkalab.patterns;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import java.util.concurrent.ExecutionException;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.errors.GroupNotEmptyException;
import org.apache.kafka.common.errors.GroupIdNotFoundException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.stereotype.Component;

/**
 * Event sourcing + CQRS on one topic ({@code lab.patterns.account-events}, key = accountId, kept forever).
 *
 * <pre>
 * COMMAND side (write model)                          QUERY side (read model)
 * open / deposit / withdraw                            projector listener (own consumer group)
 *   load aggregate (balance, version)                    applies events → AccountView (balance, history)
 *   validate (no overdraft, must be open)                skips versions it already has (idempotent)
 *   append event "TYPE|amount|version|eventId"           rebuild = clear + seek to beginning + replay
 *   update aggregate
 * </pre>
 *
 * The read model is EVENTUALLY consistent: right after a command it may lag a few ms.
 * Lab simplification: the write model is in memory; a real one rebuilds itself from its events (or a
 * snapshot + newer events) on start, and uses optimistic concurrency (expected version) between writers.
 */
@Component
public class AccountEventSourcing {

    static final String PROJECTION_ID = "account-projection";
    static final String PROJECTION_GROUP = "lab-account-projection";

    private final KafkaTemplate<String, String> template;
    private final KafkaListenerEndpointRegistry registry;
    private final KafkaAdmin kafkaAdmin;
    private final Map<String, Aggregate> writeModel = new ConcurrentHashMap<>();
    private final Map<String, AccountView> readModel = new ConcurrentHashMap<>();

    public AccountEventSourcing(KafkaTemplate<String, String> template, KafkaListenerEndpointRegistry registry,
                                KafkaAdmin kafkaAdmin) {
        this.template = template;
        this.registry = registry;
        this.kafkaAdmin = kafkaAdmin;
    }

    // ── command side ────────────────────────────────────────────────────
    public synchronized String open(String accountId) {
        if (writeModel.containsKey(accountId)) {
            throw new IllegalStateException("account " + accountId + " already open");
        }
        return append(accountId, new Aggregate(BigDecimal.ZERO, 0), "OPENED", BigDecimal.ZERO);
    }

    public synchronized String deposit(String accountId, BigDecimal amount) {
        Aggregate a = load(accountId);
        requirePositive(amount);
        return append(accountId, a, "DEPOSITED", amount);
    }

    public synchronized String withdraw(String accountId, BigDecimal amount) {
        Aggregate a = load(accountId);
        requirePositive(amount);
        if (a.balance().compareTo(amount) < 0) {
            // Rejected commands produce NO event — events are facts that happened.
            throw new IllegalStateException("insufficient funds: balance " + a.balance() + " < " + amount);
        }
        return append(accountId, a, "WITHDRAWN", amount);
    }

    public Aggregate writeModel(String accountId) {
        return writeModel.get(accountId);
    }

    private Aggregate load(String accountId) {
        Aggregate a = writeModel.get(accountId);
        if (a == null) {
            throw new IllegalStateException("account " + accountId + " is not open");
        }
        return a;
    }

    private static void requirePositive(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be > 0");
        }
    }

    private String append(String accountId, Aggregate current, String type, BigDecimal amount) {
        long version = current.version() + 1;
        String eventId = UUID.randomUUID().toString().substring(0, 8);
        template.send(PatternsConfig.Topics.ACCOUNT_EVENTS, accountId,
                type + "|" + amount.toPlainString() + "|" + version + "|" + eventId).join(); // durable first
        writeModel.put(accountId, apply(current, type, amount, version));                 // then in-memory state
        return type + " v" + version;
    }

    static Aggregate apply(Aggregate a, String type, BigDecimal amount, long version) {
        return switch (type) {
            case "OPENED" -> new Aggregate(BigDecimal.ZERO, version);
            case "DEPOSITED" -> new Aggregate(a.balance().add(amount), version);
            case "WITHDRAWN" -> new Aggregate(a.balance().subtract(amount), version);
            default -> throw new IllegalArgumentException("unknown event " + type);
        };
    }

    // ── query side ──────────────────────────────────────────────────────
    @KafkaListener(id = PROJECTION_ID, groupId = PROJECTION_GROUP, topics = PatternsConfig.Topics.ACCOUNT_EVENTS)
    public void project(ConsumerRecord<String, String> r) {
        String[] p = r.value().split("\\|");
        String type = p[0];
        BigDecimal amount = new BigDecimal(p[1]);
        long version = Long.parseLong(p[2]);
        readModel.compute(r.key(), (id, view) -> {
            AccountView v = view == null ? new AccountView(BigDecimal.ZERO, 0, new ArrayList<>()) : view;
            if (version <= v.version()) {
                return v; // already applied (redelivery / replay overlap) → idempotent
            }
            Aggregate next = apply(new Aggregate(v.balance(), v.version()), type, amount, version);
            List<String> history = new ArrayList<>(v.history());
            history.add("v" + version + " " + type + " " + amount.toPlainString());
            return new AccountView(next.balance(), version, history);
        });
    }

    public AccountView readModel(String accountId) {
        return readModel.get(accountId);
    }

    /**
     * Throw the read model away and rebuild it from the event log (e.g. after a projection bug fix).
     *
     * <p>Stop → delete the group's committed offsets → clear → start: with no committed offsets,
     * {@code auto.offset.reset=earliest} replays every event. Deliberately NOT a runtime seek: a seek queued
     * while the group rebalances is dropped for partitions that move ("No current assignment for partition"),
     * and the replay silently doesn't happen — the lab hit exactly that. (Other options: a NEW group id per
     * projection version — blue/green read models — or {@code kafka-consumer-groups --reset-offsets}.)
     */
    public synchronized Map<String, Object> rebuildProjection() {
        MessageListenerContainer container = registry.getListenerContainer(PROJECTION_ID);
        container.stop();                       // blocks until the consumers have left the group
        readModel.clear();
        int attempts = 0;
        try (Admin admin = Admin.create(kafkaAdmin.getConfigurationProperties())) {
            while (true) {
                attempts++;
                try {
                    admin.deleteConsumerGroups(List.of(PROJECTION_GROUP)).all().get();
                    break;
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof GroupIdNotFoundException) {
                        break;                  // nothing committed yet → nothing to reset
                    }
                    if (!(e.getCause() instanceof GroupNotEmptyException) || attempts >= 20) {
                        throw new IllegalStateException("could not reset " + PROJECTION_GROUP, e.getCause());
                    }
                    Thread.sleep(250);          // the leave-group has not reached the coordinator yet
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            container.start();
        }
        return Map.of("group", PROJECTION_GROUP, "offsetsReset", true, "deleteAttempts", attempts);
    }

    public record Aggregate(BigDecimal balance, long version) {
    }

    public record AccountView(BigDecimal balance, long version, List<String> history) {
    }
}
