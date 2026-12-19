package com.example.kafkalab.testing;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.kafka.test.context.EmbeddedKafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Phase 12: runs the Postman collection against the real app (random port, embedded broker), folder by
 * folder, top to bottom — like Newman in the Collection Runner, without Node.
 *
 * <p>Supports what the collection uses: {{variables}}, the expected-status list of each request, captures
 * {@code pm.collectionVariables.set('x', pm.response.json().field)} and pre-request
 * {@code Date.now() - n}. Other script lines are ignored (they are checked in Postman itself).
 * Catches wrong example bodies, paths and status expectations before anyone imports the file.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, kraft = true, brokerProperties = {     // 1 broker: transactions need RF 1
        "transaction.state.log.replication.factor=1", "transaction.state.log.min.isr=1"})
@AutoConfigureObservability
class PostmanCollectionRunTest {

    private static final Pattern VAR = Pattern.compile("\\{\\{([A-Za-z]+)}}");
    private static final Pattern EXPECT = Pattern.compile("to\\.be\\.oneOf\\(\\[([0-9, ]+)]\\)");
    private static final Pattern CAPTURE = Pattern.compile("set\\('([A-Za-z]+)', pm\\.response\\.json\\(\\)\\.([A-Za-z.]+)\\)");
    private static final Pattern NOW_MINUS = Pattern.compile("set\\('([A-Za-z]+)', Date\\.now\\(\\) - ([0-9]+)\\)");

    @LocalServerPort int port;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Test
    void everyRequestAnswersWithItsExpectedStatus() throws Exception {
        JsonNode collection = json.readTree(Path.of("postman/kafka-lab.postman_collection.json").toFile());
        Map<String, String> vars = new HashMap<>();
        collection.path("variable").forEach(v -> vars.put(v.path("key").asText(), v.path("value").asText()));
        vars.put("baseUrl", "http://localhost:" + port);

        List<String> failures = new ArrayList<>();
        int sent = 0;
        for (JsonNode folder : collection.path("item")) {
            for (JsonNode item : folder.path("item")) {
                String name = folder.path("name").asText() + " / " + item.path("name").asText();
                runScripts(item, "prerequest", null, vars);
                JsonNode req = item.path("request");
                String url = substitute(req.path("url").path("raw").asText(), vars);
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url.replace(" ", "%20")))
                        .timeout(Duration.ofSeconds(60));
                req.path("header").forEach(h -> b.header(h.path("key").asText(), h.path("value").asText()));
                String body = req.path("body").path("raw").asText(null);
                b.method(req.path("method").asText(), body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(substitute(body, vars)));

                HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                sent++;
                List<Integer> expected = expectedStatuses(item);
                if (!expected.contains(res.statusCode())) {
                    failures.add(name + " → " + res.statusCode() + " (expected " + expected + ") "
                            + res.body().substring(0, Math.min(200, res.body().length())));
                }
                runScripts(item, "test", res.body(), vars);
            }
        }
        assertThat(sent).isGreaterThan(100);
        assertThat(failures).as("requests with an unexpected status").isEmpty();
    }

    private List<Integer> expectedStatuses(JsonNode item) {
        for (JsonNode ev : item.path("event")) {
            for (JsonNode line : ev.path("script").path("exec")) {
                Matcher m = EXPECT.matcher(line.asText());
                if (m.find()) {
                    List<Integer> out = new ArrayList<>();
                    for (String s : m.group(1).split(",")) {
                        out.add(Integer.parseInt(s.trim()));
                    }
                    return out;
                }
            }
        }
        return List.of(200);
    }

    private void runScripts(JsonNode item, String listen, String responseBody, Map<String, String> vars) throws Exception {
        for (JsonNode ev : item.path("event")) {
            if (!listen.equals(ev.path("listen").asText())) {
                continue;
            }
            for (JsonNode line : ev.path("script").path("exec")) {
                Matcher now = NOW_MINUS.matcher(line.asText());
                if (now.find()) {
                    vars.put(now.group(1), String.valueOf(System.currentTimeMillis() - Long.parseLong(now.group(2))));
                }
                Matcher cap = CAPTURE.matcher(line.asText());
                if (cap.find() && responseBody != null && !responseBody.isBlank()) {
                    JsonNode v = json.readTree(responseBody);
                    for (String f : cap.group(2).split("\\.")) {
                        v = v.path(f);
                    }
                    vars.put(cap.group(1), v.asText());
                }
            }
        }
    }

    private static String substitute(String s, Map<String, String> vars) {
        Matcher m = VAR.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(vars.getOrDefault(m.group(1), m.group())));
        }
        return m.appendTail(out).toString();
    }
}
