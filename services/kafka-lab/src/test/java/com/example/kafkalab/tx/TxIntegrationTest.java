package com.example.kafkalab.tx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

/** Phase 6 against an in-JVM broker. */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
// A single broker cannot create __transaction_state with the default replication factor (3):
// initTransactions() then times out with "Timeout expired ... awaiting InitProducerId".
// kafka-compose.yml sets the same two values for the Docker broker.
@EmbeddedKafka(partitions = 1, kraft = true, brokerProperties = {
        "transaction.state.log.replication.factor=1",
        "transaction.state.log.min.isr=1"})
class TxIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired TxProducerService producer;
    @Autowired TxLog txLog;
    @Autowired TxController api;
    @Autowired DeliverySemanticsDemo semantics;
    @Autowired KafkaListenerEndpointRegistry registry;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired @Qualifier("txKafkaTemplate") KafkaTemplate<String, String> txTemplate;

    @BeforeEach
    void ready() {
        for (String id : List.of("tx-events-committed", "tx-events-uncommitted", "tx-invoices-committed",
                "tx-invoices-uncommitted", "tx-eos-pipeline", "tx-alo-pipeline")) {
            ContainerTestUtils.waitForAssignment(registry.getListenerContainer(id), 3);
        }
    }

    @Test
    void jdbcTransactionManagerIsStillTheDefault() {
        // A KafkaTransactionManager @Bean would have replaced it (Phase 5 wallet relies on it).
        assertThat(transactionManager).isInstanceOfAny(JdbcTransactionManager.class, DataSourceTransactionManager.class);
    }

    @Test
    void transactionalTemplateRefusesToSendOutsideATransaction() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> txTemplate.send("lab.tx.events", "x", "y"))
                .hasMessageContaining("No transaction is in process");
    }

    @Test
    void committedTransactionIsSeenByBoth_abortedOnlyByReadUncommitted() {
        String committed = producer.produce("commit", 3, 0).run();
        String aborted = producer.produce("abort", 3, 0).run();
        String marker = producer.produce("plain", 1, 0).run(); // after this, both observers are past the abort

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(txLog.count(IsolationObservers.EVENTS_COMMITTED, marker)).isEqualTo(1);
            assertThat(txLog.count(IsolationObservers.EVENTS_UNCOMMITTED, marker)).isEqualTo(1);
        });
        assertThat(txLog.count(IsolationObservers.EVENTS_COMMITTED, committed)).isEqualTo(3);
        assertThat(txLog.count(IsolationObservers.EVENTS_UNCOMMITTED, committed)).isEqualTo(3);
        assertThat(txLog.count(IsolationObservers.EVENTS_COMMITTED, aborted)).isZero();
        assertThat(txLog.count(IsolationObservers.EVENTS_UNCOMMITTED, aborted)).isEqualTo(3);
    }

    @Test
    void commitMarkerTakesAnOffset() {
        TxProducerService.Result first = producer.produce("commit", 2, 0);
        // same key would be needed for the same partition; run ids differ → compare within one transaction:
        assertThat(first.offsets()).hasSize(2);
        assertThat(first.offsets().get(1) - first.offsets().get(0)).isEqualTo(1);   // contiguous inside the tx

        TxProducerService.Result plainAfter = producer.produce("plain", 1, 0);
        if (plainAfter.partition().equals(first.partition())) {
            // marker sits right after the transaction's last record
            assertThat(plainAfter.offsets().get(0)).isGreaterThanOrEqualTo(first.offsets().get(1) + 2);
        }
    }

    @Test
    void readCommittedWaitsForTheCommit_readUncommittedDoesNot() {
        long start = System.currentTimeMillis();
        String run = producer.produce("slow-commit", 2, 2_000).run();   // returns after the commit

        await().atMost(WAIT).untilAsserted(() ->
                assertThat(txLog.count(IsolationObservers.EVENTS_COMMITTED, run)).isEqualTo(2));
        long uncommittedAt = txLog.firstSeenAt(IsolationObservers.EVENTS_UNCOMMITTED, run);
        long committedAt = txLog.firstSeenAt(IsolationObservers.EVENTS_COMMITTED, run);
        assertThat(uncommittedAt - start).isLessThan(1_500);                  // saw it while the tx was open
        assertThat(committedAt - uncommittedAt).isGreaterThanOrEqualTo(1_500); // held back until commit
    }

    @Test
    void exactlyOncePipelineProducesOneInvoice_atLeastOnceProducesADuplicate() {
        String order = "ORD-" + UUID.randomUUID().toString().substring(0, 6) + "-fail";
        api.orders(new TxController.OrdersRequest(List.of(order)));

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(txLog.count(IsolationObservers.INVOICES_COMMITTED, "INV|eos|" + order)).isEqualTo(1);
            assertThat(txLog.count(IsolationObservers.INVOICES_UNCOMMITTED, "INV|eos|" + order)).isEqualTo(2); // 1 aborted
            assertThat(txLog.count(IsolationObservers.INVOICES_COMMITTED, "INV|alo|" + order)).isEqualTo(2);    // duplicate
        });
    }

    @Test
    void deliverySemantics() {
        DeliverySemanticsDemo.Result amo = semantics.run("at-most-once");
        assertThat(amo.lost()).containsExactly("r5");
        assertThat(amo.duplicated()).isEmpty();

        DeliverySemanticsDemo.Result alo = semantics.run("at-least-once");
        assertThat(alo.lost()).isEmpty();
        assertThat(alo.duplicated()).containsExactly("r4", "r5");

        DeliverySemanticsDemo.Result eo = semantics.run("at-least-once-idempotent");
        assertThat(eo.lost()).isEmpty();
        assertThat(eo.duplicated()).isEmpty();
        assertThat(eo.timesProcessed().values()).containsOnly(1);
    }
}
