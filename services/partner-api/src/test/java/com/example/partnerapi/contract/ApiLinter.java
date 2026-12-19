package com.example.partnerapi.contract;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The API style guide as executable rules. Runs on the generated OpenAPI document, so a rule
 * broken anywhere in the code (an annotation, a DTO, a missing header) fails the build.
 *
 * <p>Each rule has an id used in failure messages and in {@code docs/api-contract.md}.
 */
final class ApiLinter {

    /** One finding. */
    record Violation(String rule, String where, String message) {
        @Override
        public String toString() {
            return "[%s] %s: %s".formatted(rule, where, message);
        }
    }

    private static final Pattern SEGMENT = Pattern.compile("[a-z][a-z0-9-]*|\\{[a-z][a-zA-Z0-9]*}");
    private static final Pattern CAMEL = Pattern.compile("[a-z][a-zA-Z0-9]*");
    private static final Set<String> REQUEST_TYPES = Set.of(
            "application/json", "application/merge-patch+json", "multipart/form-data");
    private static final Set<String> PUBLIC_OPERATIONS = Set.of("GET /v1", "GET /v2");

    private final OpenApiSpec spec;
    private final List<Violation> out = new ArrayList<>();

    private ApiLinter(OpenApiSpec spec) {
        this.spec = spec;
    }

    static List<Violation> lint(OpenApiSpec spec) {
        ApiLinter l = new ApiLinter(spec);
        l.run();
        return l.out;
    }

    private void fail(String rule, String where, String message) {
        out.add(new Violation(rule, where, message));
    }

    private void run() {
        Map<String, String> operationIds = new HashMap<>();
        spec.root.path("paths").fieldNames().forEachRemaining(this::pathRules);
        for (OpenApiSpec.Op op : spec.operations()) {
            String where = op.id();
            JsonNode n = op.node();

            // operation-id: explicit, camelCase, unique. Generated ids ("create_2") change when code moves.
            String oid = n.path("operationId").asText("");
            if (!CAMEL.matcher(oid).matches()) {
                fail("operation-id", where, "operationId '%s' must be explicit camelCase (no generated suffixes)".formatted(oid));
            } else if (operationIds.put(oid, where) != null) {
                fail("operation-id", where, "operationId '%s' is also used by %s".formatted(oid, operationIds.get(oid)));
            }
            // documented: every operation has a summary and a tag.
            if (n.path("summary").asText("").isBlank()) {
                fail("documented", where, "missing summary");
            }
            if (!n.path("tags").isArray() || n.path("tags").isEmpty()) {
                fail("documented", where, "missing tag");
            }

            JsonNode responses = n.path("responses");
            boolean secured = !PUBLIC_OPERATIONS.contains(where);
            // secured: every non-public operation declares the OAuth2 scope it needs.
            if (secured && !hasOAuthScope(n)) {
                fail("secured", where, "no OAuth2 scope declared (missing @PreAuthorize scope?)");
            }
            // standard-errors: what every operation can return.
            for (String code : secured ? List.of("400", "401", "403", "429", "500") : List.of("400", "500")) {
                if (!responses.has(code)) {
                    fail("standard-errors", where, "response %s is not documented".formatted(code));
                }
            }
            // problem-json: errors are RFC 9457 documents.
            responses.fields().forEachRemaining(e -> {
                if (e.getKey().matches("[45]\\d\\d")) {
                    JsonNode r = spec.resolve(e.getValue());
                    if (r == null || !r.path("content").has("application/problem+json")) {
                        fail("problem-json", where, "%s must be application/problem+json".formatted(e.getKey()));
                    }
                }
            });
            // created-location: 201 says where the new resource lives.
            if (responses.has("201") && !spec.resolve(responses.get("201")).path("headers").has("Location")) {
                fail("created-location", where, "201 must document the Location header");
            }
            // delete-no-content: DELETE answers 204, not 200 with a body.
            if (op.method().equals("delete") && (!responses.has("204") || responses.has("200"))) {
                fail("delete-no-content", where, "DELETE must answer 204 (and not 200)");
            }
            // conditional-write: PUT/PATCH take If-Match; where it is accepted a mismatch is documented (412);
            // where it is mandatory (428) the parameter says so, or generated clients treat it as optional.
            JsonNode ifMatch = parameter(n, "header", "If-Match");
            if ((op.method().equals("put") || op.method().equals("patch")) && ifMatch == null) {
                fail("conditional-write", where, "PUT/PATCH must take an If-Match header");
            }
            if (ifMatch != null && !responses.has("412")) {
                fail("conditional-write", where, "If-Match operations must document 412");
            }
            if (responses.has("428") && (ifMatch == null || !ifMatch.path("required").asBoolean())) {
                fail("conditional-write", where, "documents 428, so the If-Match parameter must be required");
            }
            // patch-merge: PATCH bodies are JSON Merge Patch.
            JsonNode body = n.path("requestBody").path("content");
            if (op.method().equals("patch") && !(body.size() == 1 && body.has("application/merge-patch+json"))) {
                fail("patch-merge", where, "PATCH must consume only application/merge-patch+json");
            }
            // patch-optional: a merge patch sends any subset, so its schema has no required
            // members (at any depth). Typed clients send null for unset required members, and
            // null in a merge patch means "clear".
            JsonNode patchSchema = body.path("application/merge-patch+json").path("schema");
            if (op.method().equals("patch") && !patchSchema.isMissingNode()) {
                requireNoRequired(spec, where, spec.resolve(patchSchema), "body", new java.util.HashSet<>());
            }
            // request-media: only the media types the style guide allows.
            body.fieldNames().forEachRemaining(mt -> {
                if (!REQUEST_TYPES.contains(mt)) {
                    fail("request-media", where, "request media type %s is not allowed".formatted(mt));
                }
            });
            parameterRules(where, n);
            // success-schema: a 2xx response with JSON content has a schema.
            responses.fields().forEachRemaining(e -> {
                if (e.getKey().startsWith("2")) {
                    JsonNode json = spec.resolve(e.getValue()).path("content").path("application/json");
                    if (!json.isMissingNode() && json.path("schema").isMissingNode()) {
                        fail("success-schema", where, "%s application/json has no schema".formatted(e.getKey()));
                    }
                }
            });
        }
        // camel-properties: JSON members are camelCase everywhere.
        spec.root.path("components").path("schemas").fields().forEachRemaining(s ->
                s.getValue().path("properties").fieldNames().forEachRemaining(p -> {
                    if (!CAMEL.matcher(p).matches()) {
                        fail("camel-properties", "schema " + s.getKey(), "property '%s' is not camelCase".formatted(p));
                    }
                }));
        // string-bounds: minimum/maximum mean nothing on a string (generators warn and drop them).
        spec.root.path("components").path("schemas").fields().forEachRemaining(s ->
                s.getValue().path("properties").fields().forEachRemaining(p -> {
                    JsonNode prop = p.getValue();
                    if ("string".equals(prop.path("type").asText()) && (prop.has("minimum") || prop.has("maximum"))) {
                        fail("string-bounds", "schema " + s.getKey(), "string property '%s' has a numeric bound".formatted(p.getKey()));
                    }
                }));
    }

    private void pathRules(String path) {
        // path-format: /v<major>, lower-case kebab segments, camelCase {params}, no trailing slash.
        if (!path.matches("/v[1-9][0-9]*(/.*)?")) {
            fail("path-format", path, "public paths start with the major version (/v1, /v2)");
        }
        if (path.length() > 1 && path.endsWith("/")) {
            fail("path-format", path, "no trailing slash");
        }
        for (String seg : path.substring(1).split("/")) {
            if (!SEGMENT.matcher(seg).matches()) {
                fail("path-format", path, "segment '%s' must be lower-case kebab-case or {camelCase}".formatted(seg));
            }
        }
    }

    private void parameterRules(String where, JsonNode op) {
        for (JsonNode p : op.path("parameters")) {
            JsonNode param = spec.resolve(p);
            String name = param.path("name").asText();
            JsonNode ps = param.path("schema");
            if ("string".equals(ps.path("type").asText()) && (ps.has("minimum") || ps.has("maximum"))) {
                fail("string-bounds", where, "string parameter '%s' has a numeric bound".formatted(name));
            }
            if (param.path("in").asText().equals("query")) {
                // camel-parameters
                if (!CAMEL.matcher(name).matches()) {
                    fail("camel-parameters", where, "query parameter '%s' is not camelCase".formatted(name));
                }
                // bounded-page-size: no unbounded page sizes (OWASP API4).
                if ((name.equals("limit") || name.equals("size")) && !spec.resolve(param.path("schema")).has("maximum")) {
                    fail("bounded-page-size", where, "'%s' needs a maximum".formatted(name));
                }
            }
        }
    }

    private JsonNode parameter(JsonNode op, String in, String name) {
        for (JsonNode p : op.path("parameters")) {
            JsonNode param = spec.resolve(p);
            if (param.path("in").asText().equals(in) && param.path("name").asText().equalsIgnoreCase(name)) {
                return param;
            }
        }
        return null;
    }

    private static boolean hasOAuthScope(JsonNode op) {
        for (JsonNode requirement : op.path("security")) {
            if (requirement.path("oauth2").isArray() && !requirement.path("oauth2").isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void requireNoRequired(OpenApiSpec spec, String where, JsonNode schema, String path, java.util.Set<String> seen) {
        if (schema == null || schema.isMissingNode() || !seen.add(path)) {
            return;
        }
        if (schema.path("required").size() > 0) {
            fail("patch-optional", where, "merge-patch schema %s has required members %s".formatted(path, schema.get("required")));
        }
        schema.path("properties").fields().forEachRemaining(e ->
                requireNoRequired(spec, where, spec.resolve(e.getValue()), path + "." + e.getKey(), seen));
    }
}
