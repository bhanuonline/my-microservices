package com.example.kafkalab.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Phase 12: keeps postman/kafka-lab.postman_collection.json in sync with the code.
 *
 * <p>Reads the live OpenAPI spec (springdoc, /v3/api-docs), writes it to target/openapi.json, and fails when
 * an endpoint has no request in the collection (path variables match any single segment). Add a controller method → this test tells you to add it
 * to Postman (and the docs).
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, kraft = true)
@AutoConfigureMockMvc
class PostmanCoverageTest {

    private static final Path COLLECTION = Path.of("postman/kafka-lab.postman_collection.json");
    private static final Set<String> HTTP = Set.of("get", "post", "put", "delete", "patch");

    @Autowired MockMvc mvc;
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void everyEndpointHasAPostmanRequest() throws Exception {
        String spec = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target/openapi.json"), spec);

        Set<String> endpoints = new TreeSet<>();
        Iterator<Map.Entry<String, JsonNode>> paths = json.readTree(spec).path("paths").fields();
        while (paths.hasNext()) {
            Map.Entry<String, JsonNode> p = paths.next();
            p.getValue().fieldNames().forEachRemaining(m -> {
                if (HTTP.contains(m)) {
                    endpoints.add(m.toUpperCase() + " " + p.getKey());
                }
            });
        }
        assertThat(endpoints).as("OpenAPI paths").hasSizeGreaterThan(50);

        Set<String> requests = new TreeSet<>();
        collect(json.readTree(COLLECTION.toFile()).path("item"), requests);

        // a request matches when its method is equal and its path fits the template ({id} = one segment,
        // so both "/topics/{{opsTopic}}" and "/topics/lab.ops.demo" cover "/topics/{topic}")
        List<String> missing = endpoints.stream()
                .filter(e -> requests.stream().noneMatch(r -> r.matches(toRegex(e))))
                .toList();
        assertThat(missing).as("endpoints with no request in %s", COLLECTION).isEmpty();
    }

    private static void collect(JsonNode items, Set<String> out) {
        for (JsonNode item : items) {
            if (item.has("item")) {
                collect(item.path("item"), out);
            }
            JsonNode req = item.path("request");
            if (!req.isMissingNode()) {
                JsonNode url = req.path("url");
                String raw = url.isTextual() ? url.asText() : url.path("raw").asText();
                String path = raw.replace("{{baseUrl}}", "");
                int q = path.indexOf('?');
                out.add(req.path("method").asText() + " " + (q >= 0 ? path.substring(0, q) : path));
            }
        }
    }

    /** "GET /a/{id}/b" → regex "GET /a/[^/]+/b" */
    private static String toRegex(String endpoint) {
        StringBuilder rx = new StringBuilder();
        for (String part : endpoint.split("\\{[^}/]+}", -1)) {
            if (!rx.isEmpty()) {
                rx.append("[^/]+");
            }
            rx.append(java.util.regex.Pattern.quote(part));
        }
        return rx.toString();
    }
}
