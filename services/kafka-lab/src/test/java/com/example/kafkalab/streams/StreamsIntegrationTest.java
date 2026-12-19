package com.example.kafkalab.streams;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;

import org.apache.kafka.streams.KafkaStreams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.MockMvc;

import com.example.kafkalab.streams.StreamsModel.Customer;
import com.example.kafkalab.streams.StreamsModel.CustomerTotals;
import com.example.kafkalab.streams.StreamsModel.Order;
import com.example.kafkalab.streams.StreamsModel.Payment;
import com.example.kafkalab.streams.StreamsModel.Product;

/** The real KafkaStreams instance (Spring-managed) against an in-JVM broker. */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@EmbeddedKafka(partitions = 1, kraft = true)
class StreamsIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(45);

    @Autowired StreamsController api;
    @Autowired StreamsQueryService query;
    @Autowired StreamsOutputLog outputs;
    @Autowired MockMvc mvc;

    @BeforeEach
    void running() {
        await().atMost(WAIT).until(() -> query.state() == KafkaStreams.State.RUNNING);
    }

    @Test
    void endToEnd_enrichAggregateJoin_andInteractiveQueries() {
        api.customer(new Customer("it-c1", "Asha", "GOLD"));
        api.product(new Product("it-p1", "TV", "electronics"));
        // Tables must be loaded before the order arrives (a stream-table join is not retroactive)
        await().atMost(WAIT).ignoreExceptions().untilAsserted(() -> {
            assertThat(query.customer("it-c1")).isNotNull();
            assertThat(query.product("it-p1")).isNotNull();
        });

        Order o = api.order(new Order(null, "it-c1", "it-p1", 1, new BigDecimal("700")), 2);   // sent twice
        api.payment(new Payment(null, o.orderId(), new BigDecimal("700")));

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(outputs.of(LabTopology.ORDERS_ENRICHED))
                    .anySatisfy(v -> assertThat(v).startsWith("it-c1 → ").contains("\"tier\":\"GOLD\"", "electronics"));
            assertThat(outputs.of(LabTopology.ORDERS_LARGE)).anySatisfy(v -> assertThat(v).contains(o.orderId()));
            assertThat(outputs.of(LabTopology.ORDERS_PAID)).anySatisfy(v -> assertThat(v).contains(o.orderId()));
        });

        await().atMost(WAIT).ignoreExceptions().untilAsserted(() -> {
            Map<String, Object> r = query.customerTotals("it-c1");
            CustomerTotals t = (CustomerTotals) r.get("totals");
            assertThat(t.orders()).isEqualTo(1);                          // duplicate dropped
            assertThat(t.totalSpend()).isEqualByComparingTo("700");
            assertThat(r.get("activeHost")).isEqualTo("localhost:8120");  // application.server
        });
        await().atMost(WAIT).ignoreExceptions().untilAsserted(() ->
                assertThat(query.categoryCounts("electronics", 5)).isNotEmpty());   // open window, pre-suppress
    }

    @Test
    void invalidAndPoisonOrdersDoNotStopTheApp() throws Exception {
        mvc.perform(post("/kafka/streams/orders/raw").contentType(MediaType.TEXT_PLAIN).content("{oops"))
                .andExpect(status().isOk());
        Order bad = api.order(new Order(null, "it-c2", "it-p1", 0, new BigDecimal("5")), 1);

        await().atMost(WAIT).untilAsserted(() ->
                assertThat(outputs.of(LabTopology.ORDERS_INVALID)).anySatisfy(v -> assertThat(v).startsWith(bad.orderId())));
        assertThat(query.state()).isEqualTo(KafkaStreams.State.RUNNING);
    }

    @Test
    void restEndpoints_stateTopologyAndNotFound() throws Exception {
        mvc.perform(get("/kafka/streams/state"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RUNNING"))
                .andExpect(jsonPath("$.threads.length()").value(2));
        String topology = mvc.perform(get("/kafka/streams/topology")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(topology).contains("Sub-topology", "dedupe", "KSTREAM-AGGREGATE", "-repartition");
        mvc.perform(get("/kafka/streams/customers/nobody/totals")).andExpect(status().isNotFound());
    }
}
