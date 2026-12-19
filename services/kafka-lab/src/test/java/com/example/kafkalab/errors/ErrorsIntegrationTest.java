package com.example.kafkalab.errors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;

/** Phase 5 against an in-JVM broker. */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, kraft = true)
class ErrorsIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired ErrorsController api;
    @Autowired ErrorLog log;
    @Autowired CommandProcessor processor;
    @Autowired WalletService wallet;
    @Autowired WalletListener walletListener;
    @Autowired KafkaListenerEndpointRegistry registry;

    @BeforeEach
    void ready() {
        processor.setBugFixed(false);
        for (String id : List.of("errors-blocking", "errors-nonblocking", "errors-wallet", "errors-blocking-dlt-monitor")) {
            MessageListenerContainer c = registry.getListenerContainer(id);
            ContainerTestUtils.waitForAssignment(c, 3);
        }
    }

    // ── blocking ────────────────────────────────────────────────────────

    @Test
    void blocking_transientSucceedsOnThirdAttempt_fatalGoesStraightToDlt_alwaysAfterFourAttempts() {
        Map<String, String> ids = ids(api.send("blocking", new ErrorsController.SendRequest(
                List.of("TRANSIENT:2", "FATAL", "ALWAYS"), null)));

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(types(ids.get("TRANSIENT"))).containsExactly("ATTEMPT_FAILED", "ATTEMPT_FAILED", "SUCCEEDED");
            assertThat(types(ids.get("FATAL"))).containsExactly("ATTEMPT_FAILED", "DLT_RECEIVED");
            assertThat(types(ids.get("ALWAYS"))).containsExactly(
                    "ATTEMPT_FAILED", "ATTEMPT_FAILED", "ATTEMPT_FAILED", "ATTEMPT_FAILED", "DLT_RECEIVED");
        });

        ErrorLog.DltRecord fatal = dltRecord(ids.get("FATAL"));
        assertThat(fatal.dltTopic()).isEqualTo("lab.errors.blocking.DLT");
        assertThat(fatal.originalTopic()).isEqualTo("lab.errors.blocking");
        assertThat(fatal.partition()).isEqualTo(fatal.originalPartition());   // same partition number
        assertThat(fatal.originalGroup()).isEqualTo("lab-errors-blocking");
        assertThat(fatal.exception()).endsWith("FatalProcessingException");
        assertThat(fatal.exceptionMessage()).contains("amount must be > 0");
    }

    @Test
    void blocking_keepsOrder_laterRecordWaitsForTheRetriedOne() {
        Map<String, String> ids = ids(api.send("blocking", new ErrorsController.SendRequest(List.of("TRANSIENT:2", "OK"), "same-key")));

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(succeededSeq(ids.get("OK"))).isGreaterThan(succeededSeq(ids.get("TRANSIENT")));
        });
    }

    // ── non-blocking ────────────────────────────────────────────────────

    @Test
    void nonBlocking_laterRecordOvertakes_retryHappensOnRetryTopics() {
        Map<String, String> ids = ids(api.send("nonblocking", new ErrorsController.SendRequest(List.of("TRANSIENT:2", "OK"), "same-key")));

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(succeededSeq(ids.get("OK"))).isLessThan(succeededSeq(ids.get("TRANSIENT")));
            assertThat(log.events(ids.get("TRANSIENT"))).extracting(ErrorLog.Event::topic).containsExactly(
                    "lab.errors.nonblocking", "lab.errors.nonblocking-retry-0", "lab.errors.nonblocking-retry-1");
        });
    }

    @Test
    void nonBlocking_fatalSkipsRetryTopics_alwaysGoesThroughAllOfThem() {
        Map<String, String> ids = ids(api.send("nonblocking", new ErrorsController.SendRequest(List.of("FATAL", "ALWAYS"), null)));

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(log.events(ids.get("FATAL"))).extracting(ErrorLog.Event::topic)
                    .containsExactly("lab.errors.nonblocking", "lab.errors.nonblocking-dlt");
            assertThat(log.events(ids.get("ALWAYS"))).extracting(ErrorLog.Event::topic).containsExactly(
                    "lab.errors.nonblocking", "lab.errors.nonblocking-retry-0", "lab.errors.nonblocking-retry-1",
                    "lab.errors.nonblocking-retry-2", "lab.errors.nonblocking-dlt");
        });
    }

    // ── replay ──────────────────────────────────────────────────────────

    @Test
    void dltRecordSucceedsWhenReplayedAfterTheBugIsFixed() {
        String id = ids(api.send("blocking", new ErrorsController.SendRequest(List.of("ALWAYS"), null))).get("ALWAYS");
        await().atMost(WAIT).until(() -> types(id).contains("DLT_RECEIVED"));

        api.bug(true);
        DltReplayer.Result result = api.replay("blocking");

        assertThat(result.values()).anyMatch(v -> v.endsWith(id));
        await().atMost(WAIT).untilAsserted(() -> assertThat(types(id)).endsWith("REPLAYED", "SUCCEEDED"));
    }

    // ── idempotent consumer ─────────────────────────────────────────────

    @Test
    void duplicateDeliveriesChangeTheBalanceOnlyOnce() {
        String account = "acc-" + UUID.randomUUID();
        api.credit(new ErrorsController.CreditRequest(null, account, new BigDecimal("50.00"), 3, false));
        api.credit(new ErrorsController.CreditRequest(null, account, new BigDecimal("25.00"), 1, true)); // crash after commit

        await().atMost(WAIT).untilAsserted(() -> assertThat(wallet.balance(account)).isEqualByComparingTo("75.00"));
        await().pollDelay(Duration.ofSeconds(1)).atMost(WAIT).untilAsserted(() ->
                assertThat(wallet.balance(account)).isEqualByComparingTo("75.00"));
        assertThat(walletListener.stats().duplicatesSkipped()).isGreaterThanOrEqualTo(3); // 2 copies + 1 redelivery
    }

    // ── helpers ─────────────────────────────────────────────────────────

    /** behavior → command id (one command per behavior in these tests). */
    private static Map<String, String> ids(List<Map<String, String>> sent) {
        return sent.stream().collect(java.util.stream.Collectors.toMap(
                m -> m.get("value").split(":")[0], m -> m.get("commandId")));
    }

    private List<String> types(String commandId) {
        return log.events(commandId).stream().map(ErrorLog.Event::type).toList();
    }

    private long succeededSeq(String commandId) {
        return log.events(commandId).stream().filter(e -> e.type().equals("SUCCEEDED"))
                .mapToLong(ErrorLog.Event::seq).findFirst().orElseThrow(() -> new AssertionError("not succeeded yet"));
    }

    private ErrorLog.DltRecord dltRecord(String commandId) {
        return log.dltRecords().stream().filter(d -> d.value().endsWith(commandId)).findFirst().orElseThrow();
    }
}
