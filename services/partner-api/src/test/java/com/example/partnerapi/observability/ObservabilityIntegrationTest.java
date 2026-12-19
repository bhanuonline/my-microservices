package com.example.partnerapi.observability;

import brave.handler.MutableSpan;
import brave.handler.SpanHandler;
import brave.propagation.TraceContext;
import com.example.partnerapi.job.JobWorker;
import com.example.partnerapi.support.TestTokens;
import com.example.partnerapi.webhook.WebhookDispatcher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 8: metrics, tracing and the Grafana/Prometheus files that depend on them.
 * <p>
 * Traffic is generated once through real flows (product and order calls, an idempotent replay,
 * a report job, webhook deliveries to a 200 and a 410 receiver), then:
 * <ul>
 *   <li>the scrape endpoint is protected (METRICS role only);</li>
 *   <li>request metrics carry {@code partner}, {@code operation} and {@code errorCode};</li>
 *   <li>every metric and label the dashboard and alert rules query exists in a real scrape, so
 *       a renamed metric breaks the build instead of silently emptying a panel or an alert;</li>
 *   <li>jobs and webhook deliveries produce spans, with their SQL as child spans.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability          // Boot disables metrics export and tracing in tests by default
@Import({TestTokens.class, ObservabilityIntegrationTest.Spans.class})
class ObservabilityIntegrationTest {

    static final Path DASHBOARD = Path.of("../../observability/grafana/dashboards/partner-api.json");
    static final Path ALERTS = Path.of("../../observability/grafana/provisioning/alerting/partner-api-alerts.yml");

    /** Collects finished spans in memory (no Zipkin in tests). */
    @TestConfiguration
    static class Spans {
        static final List<MutableSpan> FINISHED = new CopyOnWriteArrayList<>();

        @Bean
        SpanHandler collectingSpanHandler() {
            return new SpanHandler() {
                @Override
                public boolean end(TraceContext context, MutableSpan span, Cause cause) {
                    FINISHED.add(span);
                    return true;
                }
            };
        }
    }

    static HttpServer receiver;
    static String okUrl;
    static String goneUrl;
    static final String PARTNER = "obs-" + UUID.randomUUID().toString().substring(0, 8);
    static boolean exercised;
    static String jobId;

    @BeforeAll
    static void startReceiver() throws Exception {
        receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        receiver.createContext("/ok", ex -> {
            ex.getRequestBody().readAllBytes();
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        receiver.createContext("/gone", ex -> {
            ex.getRequestBody().readAllBytes();
            ex.sendResponseHeaders(410, -1);
            ex.close();
        });
        receiver.start();
        String base = "http://127.0.0.1:" + receiver.getAddress().getPort();
        okUrl = base + "/ok";
        goneUrl = base + "/gone";
    }

    @AfterAll
    static void stopReceiver() {
        receiver.stop(0);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JobWorker worker;
    @Autowired WebhookDispatcher dispatcher;

    private static String token() {
        return "Bearer " + TestTokens.partner(PARTNER,
                "products.read products.write orders.read orders.write reports.read webhooks.manage");
    }

    private MvcResult call(MockHttpServletRequestBuilder req, int expected) throws Exception {
        return mvc.perform(req.header(HttpHeaders.AUTHORIZATION, token())).andExpect(status().is(expected)).andReturn();
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    /** One pass of realistic traffic that touches every meter the dashboard and alerts use. */
    @BeforeEach
    void exercise() throws Exception {
        if (exercised) {
            return;
        }
        exercised = true;
        dispatcher.drain();
        worker.drain();
        for (String url : List.of(okUrl, goneUrl)) {
            call(post("/v1/webhooks").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"url\":\"%s\",\"events\":[\"job.completed\"]}".formatted(url)), 201);
        }
        String productId = body(call(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"sku":"OBS-%s","name":"Observed","category":"TOOLS","price":{"amount":"5.00","currency":"INR"},
                 "stockQuantity":10,"status":"ACTIVE"}""".formatted(UUID.randomUUID().toString().substring(0, 8).toUpperCase())), 201))
                .get("id").asText();
        call(get("/v1/products/" + productId), 200);
        call(get("/v1/products/" + UUID.randomUUID()), 404);
        String order = """
                {"shippingAddress":{"recipient":"A","line1":"B","city":"C","postalCode":"560001","country":"IN"},
                 "items":[{"productId":"%s","quantity":1}]}""".formatted(productId);
        String key = UUID.randomUUID().toString();
        call(post("/v1/orders").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(order), 201);
        call(post("/v1/orders").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(order), 201);

        MvcResult report = call(post("/v1/reports").contentType(MediaType.APPLICATION_JSON).content(
                "{\"createdFrom\":\"%s\",\"createdTo\":\"%s\"}".formatted(
                        Instant.now().minus(1, ChronoUnit.HOURS), Instant.now().plus(1, ChronoUnit.HOURS))), 202);
        jobId = body(report).get("id").asText();
        assertThat(worker.drain()).isGreaterThanOrEqualTo(1);
        assertThat(dispatcher.drain()).isGreaterThanOrEqualTo(2);     // job.completed → /ok and /gone
    }

    private static String basic(String user, String password) {
        return "Basic " + java.util.Base64.getEncoder().encodeToString((user + ":" + password).getBytes());
    }

    private String scrape() throws Exception {
        return mvc.perform(get("/actuator/prometheus").header(HttpHeaders.AUTHORIZATION, basic("prometheus", "prometheus-password")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andReturn().getResponse().getContentAsString();
    }

    /** Series lines (no comments) of one metric. */
    private static List<String> series(String scrape, String metric) {
        return scrape.lines().filter(l -> l.startsWith(metric + "{") || l.startsWith(metric + " ")).toList();
    }

    @Test
    @DisplayName("/actuator/prometheus: METRICS role only; operators, partners and anonymous callers are refused")
    void scrapeIsProtected() throws Exception {
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").header(HttpHeaders.AUTHORIZATION, basic("prometheus", "wrong"))).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").header(HttpHeaders.AUTHORIZATION, basic("ops", "ops-password"))).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/prometheus").header(HttpHeaders.AUTHORIZATION, token())).andExpect(status().isUnauthorized());
        // Not exposed: looks like any unknown path (no hint that it exists).
        mvc.perform(get("/actuator/metrics")).andExpect(status().isNotFound());
        assertThat(scrape()).contains("# TYPE http_server_requests_seconds");
    }

    @Test
    @DisplayName("http.server.requests is tagged with partner, operationId and the problem errorCode")
    void requestMetricsAreTagged() throws Exception {
        List<String> lines = series(scrape(), "http_server_requests_seconds_count");
        assertThat(lines).anySatisfy(l -> assertThat(l)
                .contains("operation=\"getProduct\"", "partner=\"" + PARTNER + "\"", "status=\"200\"", "errorCode=\"none\"",
                        "application=\"partner-api\""));
        assertThat(lines).anySatisfy(l -> assertThat(l)
                .contains("operation=\"getProduct\"", "partner=\"" + PARTNER + "\"", "status=\"404\"")
                .doesNotContain("errorCode=\"none\""));
        // Bounded: no ids in any tag, even though the URL contained one.
        assertThat(lines).noneMatch(l -> l.matches(".*[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-.*"));
        // SLO buckets for the latency alert (le="1.0").
        assertThat(series(scrape(), "http_server_requests_seconds_bucket")).anyMatch(l -> l.contains("le=\"1.0\""));
    }

    @Test
    @DisplayName("business metrics: replays, job outcomes, webhook outcomes, lag, circuit-breaker trips, backlog gauges")
    void businessMetrics() throws Exception {
        String s = scrape();
        assertThat(series(s, "partner_api_idempotency_replays_total"))
                .anyMatch(l -> l.contains("partner=\"" + PARTNER + "\"") && !l.endsWith(" 0.0"));
        assertThat(series(s, "partner_api_job_run_seconds_count"))
                .anyMatch(l -> l.contains("type=\"ORDER_REPORT\"") && l.contains("outcome=\"succeeded\""));
        assertThat(series(s, "partner_api_job_queue_wait_seconds_count")).isNotEmpty();
        assertThat(series(s, "partner_api_webhook_delivery_seconds_count"))
                .anyMatch(l -> l.contains("outcome=\"success\"") && l.contains("event=\"job.completed\""))
                .anyMatch(l -> l.contains("outcome=\"gone\"") && l.contains("partner=\"" + PARTNER + "\""));
        assertThat(series(s, "partner_api_webhook_delivery_lag_seconds_bucket")).isNotEmpty();
        assertThat(series(s, "partner_api_webhook_disabled_total")).anyMatch(l -> l.contains("reason=\"gone\""));
        assertThat(series(s, "partner_api_jobs_active")).hasSize(2);
        assertThat(series(s, "partner_api_webhook_pending")).hasSize(1);
        assertThat(series(s, "partner_api_webhook_oldest_pending_age_seconds")).hasSize(1);
    }

    private static final Pattern SELECTOR = Pattern.compile("([a-zA-Z_:][a-zA-Z0-9_:]*)\\{([^}]*)}");
    private static final Pattern LABEL = Pattern.compile("([a-zA-Z_][a-zA-Z0-9_]*)\\s*(?:=~|!~|!=|=)");
    private static final Pattern BY = Pattern.compile("by \\(([^)]*)\\)\\s*\\(\\s*(?:rate|increase)\\(([a-zA-Z_:][a-zA-Z0-9_:]*)");

    @Test
    @DisplayName("every metric and label used by the Grafana dashboard and alert rules exists in a real scrape")
    void dashboardsAndAlertsOnlyUseEmittedMetrics() throws Exception {
        List<String> exprs = new ArrayList<>();
        JsonNode dashboard = json.readTree(Files.readString(DASHBOARD));
        dashboard.findValues("expr").forEach(n -> exprs.add(n.asText()));
        dashboard.findValues("definition").forEach(n -> exprs.add(n.asText()));
        try (InputStream in = Files.newInputStream(ALERTS)) {
            collectExprs(new Yaml().load(in), exprs);
        }
        assertThat(exprs).hasSizeGreaterThan(25);

        String s = scrape();
        Set<String> problems = new TreeSet<>();
        for (String expr : exprs) {
            Matcher m = SELECTOR.matcher(expr);
            while (m.find()) {
                List<String> lines = series(s, m.group(1));
                if (lines.isEmpty()) {
                    problems.add("metric not emitted: " + m.group(1));
                    continue;
                }
                Matcher l = LABEL.matcher(m.group(2));
                while (l.find()) {
                    requireLabel(lines, m.group(1), l.group(1), problems);
                }
            }
            Matcher by = BY.matcher(expr);
            while (by.find()) {
                List<String> lines = series(s, by.group(2));
                for (String label : by.group(1).split(",")) {
                    requireLabel(lines, by.group(2), label.trim(), problems);
                }
            }
        }
        assertThat(problems).as("Dashboard/alert queries that would show no data").isEmpty();
    }

    private static void requireLabel(List<String> lines, String metric, String label, Set<String> problems) {
        if (!label.equals("le") || metric.endsWith("_bucket")) {
            if (lines.stream().noneMatch(x -> x.contains(label + "=\""))) {
                problems.add("label '" + label + "' missing on " + metric);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void collectExprs(Object node, List<String> out) {
        if (node instanceof Map<?, ?> map) {
            map.forEach((k, v) -> {
                if ("expr".equals(k) && v instanceof String str) {
                    out.add(str);
                } else {
                    collectExprs(v, out);
                }
            });
        } else if (node instanceof List<?> list) {
            list.forEach(v -> collectExprs(v, out));
        }
    }

    @Test
    @DisplayName("tracing: a job and each webhook delivery get a span, with their SQL as child spans of the same trace")
    void backgroundWorkIsTraced() {
        MutableSpan job = Spans.FINISHED.stream()
                .filter(sp -> jobId.equals(sp.tag("job.id"))).findFirst().orElseThrow();
        assertThat(job.name()).isEqualTo("job order_report");
        assertThat(job.tag("outcome")).isEqualTo("succeeded");
        assertThat(Spans.FINISHED).anyMatch(sp -> job.traceId().equals(sp.traceId()) && !sp.equals(job)
                && sp.name() != null && (sp.name().contains("query") || sp.name().contains("connection")));

        List<MutableSpan> deliveries = Spans.FINISHED.stream()
                .filter(sp -> "webhook delivery".equals(sp.name()) && PARTNER.equals(sp.tag("partner"))).toList();
        assertThat(deliveries).extracting(sp -> sp.tag("outcome")).contains("success", "gone");
        assertThat(deliveries).allSatisfy(sp -> assertThat(sp.tag("event.id")).isNotBlank());
    }

    @Test
    @DisplayName("tracing: an HTTP request's span carries operation and partner")
    void requestsAreTraced() {
        assertThat(Spans.FINISHED).anyMatch(sp -> "getProduct".equals(sp.tag("operation"))
                && PARTNER.equals(sp.tag("partner")));
    }
}
