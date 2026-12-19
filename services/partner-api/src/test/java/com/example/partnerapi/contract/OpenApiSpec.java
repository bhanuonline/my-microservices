package com.example.partnerapi.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A parsed OpenAPI 3 document with just enough helpers for linting and diffing: operations,
 * {@code $ref} resolution and a canonical (sorted, server-independent) form for snapshots.
 */
final class OpenApiSpec {

    static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    static final List<String> METHODS = List.of("get", "put", "post", "delete", "patch", "head", "options");

    /** One operation. */
    record Op(String path, String method, JsonNode node) {
        String id() {
            return method.toUpperCase() + " " + path;
        }
    }

    final JsonNode root;

    OpenApiSpec(JsonNode root) {
        this.root = root;
    }

    static OpenApiSpec parse(String json) {
        try {
            return new OpenApiSpec(canonical(MAPPER.readTree(json)));
        } catch (Exception e) {
            throw new IllegalArgumentException("Not a JSON OpenAPI document", e);
        }
    }

    /** Sorted keys, no {@code servers} (they depend on where the document was generated). */
    static JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            Map<String, JsonNode> sorted = new TreeMap<>();
            node.fields().forEachRemaining(e -> sorted.put(e.getKey(), canonical(e.getValue())));
            ObjectNode out = MAPPER.createObjectNode();
            sorted.forEach(out::set);
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = MAPPER.createArrayNode();
            node.forEach(n -> out.add(canonical(n)));
            return out;
        }
        return node;
    }

    String pretty() {
        try {
            ObjectNode copy = root.deepCopy();
            copy.remove("servers");
            return MAPPER.writeValueAsString(copy) + "\n";
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    List<Op> operations() {
        List<Op> ops = new ArrayList<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = root.path("paths").fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> path = it.next();
            for (String m : METHODS) {
                if (path.getValue().has(m)) {
                    ops.add(new Op(path.getKey(), m, path.getValue().get(m)));
                }
            }
        }
        return ops;
    }

    /** Follows {@code $ref}s within this document (null stays null). */
    JsonNode resolve(JsonNode node) {
        int hops = 0;
        while (node != null && node.has("$ref") && hops++ < 20) {
            node = root.at(node.get("$ref").asText().substring(1));
        }
        return node == null || node.isMissingNode() ? null : node;
    }

    /** Component name of a {@code $ref} ("#/components/schemas/Money" → "Money"), else null. */
    static String refName(JsonNode node) {
        if (node == null || !node.has("$ref")) {
            return null;
        }
        String ref = node.get("$ref").asText();
        return ref.substring(ref.lastIndexOf('/') + 1);
    }
}
