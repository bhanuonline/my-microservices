package com.example.partnerapi.contract;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Compares the approved contract with the current one and classifies every change as
 * <b>breaking</b> or <b>compatible</b>, following the versioning rules in the style guide (§2).
 *
 * <p>Requests and responses follow <i>opposite</i> rules, because they flow in opposite
 * directions:
 * <pre>
 *                      request (client → us)            response (us → client)
 *  member added        breaking only if required         compatible (clients ignore unknowns)
 *  member removed      breaking (we reject unknowns)     breaking (clients may read it)
 *  optional→required   breaking                          compatible
 *  required→optional   compatible                        breaking (may now be absent)
 *  enum value added    compatible                        compatible*  (*clients must tolerate unknowns)
 *  enum value removed  breaking                          compatible
 *  constraint tighter  breaking (maxLength↓, pattern…)   ignored
 *  type/format change  breaking                          breaking
 * </pre>
 * Operation level: removed operation, changed {@code operationId} (SDK method names), removed
 * success status or media type, removed success header, new required parameter or body, new
 * scope requirement: all breaking.
 */
final class ContractDiff {

    enum Kind { BREAKING, COMPATIBLE }

    /** One classified change. */
    record Change(Kind kind, String where, String what) {
        @Override
        public String toString() {
            return "%s: %s".formatted(where, what);
        }
    }

    private enum Dir { REQUEST, RESPONSE }

    /** Schemas sent outbound outside any operation (webhook payloads): compared as responses. */
    private static final Set<String> OUTBOUND_SCHEMAS = Set.of("WebhookEvent", "WebhookEventData");

    private final OpenApiSpec base;
    private final OpenApiSpec head;
    private final List<Change> changes = new ArrayList<>();
    private final Set<String> visited = new HashSet<>();

    private ContractDiff(OpenApiSpec base, OpenApiSpec head) {
        this.base = base;
        this.head = head;
    }

    static List<Change> compare(OpenApiSpec base, OpenApiSpec head) {
        ContractDiff d = new ContractDiff(base, head);
        d.run();
        if (d.changes.isEmpty() && !base.pretty().equals(head.pretty())) {
            d.changes.add(new Change(Kind.COMPATIBLE, "document", "descriptions, examples or other documentation changed"));
        }
        return d.changes;
    }

    private void breaking(String where, String what) {
        changes.add(new Change(Kind.BREAKING, where, what));
    }

    private void compatible(String where, String what) {
        changes.add(new Change(Kind.COMPATIBLE, where, what));
    }

    private void run() {
        for (OpenApiSpec.Op o : base.operations()) {
            JsonNode n = head.root.path("paths").path(o.path()).path(o.method());
            if (n.isMissingNode()) {
                breaking(o.id(), "operation removed");
            } else {
                operation(o.id(), o.node(), n);
            }
        }
        for (OpenApiSpec.Op n : head.operations()) {
            if (base.root.path("paths").path(n.path()).path(n.method()).isMissingNode()) {
                compatible(n.id(), "operation added");
            }
        }
        JsonNode baseSchemas = base.root.path("components").path("schemas");
        JsonNode headSchemas = head.root.path("components").path("schemas");
        baseSchemas.fieldNames().forEachRemaining(name -> {
            if (!headSchemas.has(name)) {
                breaking("schema " + name, "schema removed or renamed (generated client types change)");
            }
        });
        for (String name : OUTBOUND_SCHEMAS) {
            if (baseSchemas.has(name) && headSchemas.has(name)) {
                schema("webhook payload", baseSchemas.get(name), headSchemas.get(name), Dir.RESPONSE, name);
            }
        }
    }

    // ------------------------------------------------------------------ operations

    private void operation(String where, JsonNode o, JsonNode n) {
        String oldId = o.path("operationId").asText();
        String newId = n.path("operationId").asText();
        if (!oldId.equals(newId)) {
            breaking(where, "operationId changed from '%s' to '%s' (generated SDK method names change)".formatted(oldId, newId));
        }
        Set<String> oldScopes = scopes(o);
        Set<String> newScopes = scopes(n);
        for (String s : newScopes) {
            if (!oldScopes.contains(s)) {
                breaking(where, "now requires scope '%s'".formatted(s));
            }
        }
        if (o.path("deprecated").asBoolean() != n.path("deprecated").asBoolean()) {
            compatible(where, n.path("deprecated").asBoolean() ? "deprecated" : "no longer deprecated");
        }
        parameters(where, o, n);
        requestBody(where, o.path("requestBody"), n.path("requestBody"));
        responses(where, o.path("responses"), n.path("responses"));
    }

    private void parameters(String where, JsonNode o, JsonNode n) {
        for (JsonNode op : o.path("parameters")) {
            JsonNode oldP = base.resolve(op);
            JsonNode newP = findParameter(n, oldP.path("in").asText(), oldP.path("name").asText());
            String label = "%s parameter '%s'".formatted(oldP.path("in").asText(), oldP.path("name").asText());
            if (newP == null) {
                breaking(where, label + " removed");
                continue;
            }
            if (!oldP.path("required").asBoolean() && newP.path("required").asBoolean()) {
                breaking(where, label + " became required");
            } else if (oldP.path("required").asBoolean() && !newP.path("required").asBoolean()) {
                compatible(where, label + " became optional");
            }
            schema(where + " " + label, oldP.path("schema"), newP.path("schema"), Dir.REQUEST, null);
        }
        for (JsonNode np : n.path("parameters")) {
            JsonNode newP = head.resolve(np);
            if (findBaseParameter(o, newP.path("in").asText(), newP.path("name").asText()) == null) {
                String label = "%s parameter '%s'".formatted(newP.path("in").asText(), newP.path("name").asText());
                if (newP.path("required").asBoolean()) {
                    breaking(where, "new required " + label);
                } else {
                    compatible(where, "new optional " + label);
                }
            }
        }
    }

    private JsonNode findParameter(JsonNode op, String in, String name) {
        for (JsonNode p : op.path("parameters")) {
            JsonNode r = head.resolve(p);
            if (r.path("in").asText().equals(in) && r.path("name").asText().equalsIgnoreCase(name)) {
                return r;
            }
        }
        return null;
    }

    private JsonNode findBaseParameter(JsonNode op, String in, String name) {
        for (JsonNode p : op.path("parameters")) {
            JsonNode r = base.resolve(p);
            if (r.path("in").asText().equals(in) && r.path("name").asText().equalsIgnoreCase(name)) {
                return r;
            }
        }
        return null;
    }

    private void requestBody(String where, JsonNode o, JsonNode n) {
        JsonNode ob = base.resolve(o);
        JsonNode nb = head.resolve(n);
        if (ob == null && nb == null) {
            return;
        }
        if (ob == null) {
            if (nb.path("required").asBoolean()) {
                breaking(where, "now requires a request body");
            } else {
                compatible(where, "accepts an optional request body");
            }
            return;
        }
        if (nb == null) {
            compatible(where, "no longer takes a request body");
            return;
        }
        if (!ob.path("required").asBoolean() && nb.path("required").asBoolean()) {
            breaking(where, "request body became required");
        }
        ob.path("content").fields().forEachRemaining(e -> {
            JsonNode nm = nb.path("content").path(e.getKey());
            if (nm.isMissingNode()) {
                breaking(where, "request media type %s no longer accepted".formatted(e.getKey()));
            } else {
                schema(where + " request", e.getValue().path("schema"), nm.path("schema"), Dir.REQUEST, null);
            }
        });
        nb.path("content").fieldNames().forEachRemaining(mt -> {
            if (!ob.path("content").has(mt)) {
                compatible(where, "also accepts " + mt);
            }
        });
    }

    private void responses(String where, JsonNode o, JsonNode n) {
        o.fields().forEachRemaining(e -> {
            String code = e.getKey();
            boolean success = code.startsWith("2") || code.startsWith("3");
            JsonNode or = base.resolve(e.getValue());
            if (!n.has(code)) {
                if (success) {
                    breaking(where, "response %s removed".formatted(code));
                } else {
                    compatible(where, "response %s no longer documented".formatted(code));
                }
                return;
            }
            JsonNode nr = head.resolve(n.get(code));
            if (!success) {
                return;                                   // error bodies are the shared Problem schema
            }
            or.path("headers").fieldNames().forEachRemaining(h -> {
                if (!nr.path("headers").has(h)) {
                    breaking(where, "response %s no longer sends header %s".formatted(code, h));
                }
            });
            or.path("content").fields().forEachRemaining(c -> {
                JsonNode nc = nr.path("content").path(c.getKey());
                if (nc.isMissingNode()) {
                    breaking(where, "response %s no longer offers %s".formatted(code, c.getKey()));
                } else {
                    schema(where + " response " + code, c.getValue().path("schema"), nc.path("schema"), Dir.RESPONSE, null);
                }
            });
        });
        n.fieldNames().forEachRemaining(code -> {
            if (!o.has(code)) {
                compatible(where, "documents response " + code);
            }
        });
    }

    private static Set<String> scopes(JsonNode op) {
        Set<String> s = new TreeSet<>();
        for (JsonNode req : op.path("security")) {
            req.path("oauth2").forEach(x -> s.add(x.asText()));
        }
        return s;
    }

    // ------------------------------------------------------------------ schemas

    /**
     * @param where context for messages
     * @param name  component name when comparing a named schema (dedupes repeated reports)
     */
    private void schema(String where, JsonNode oRaw, JsonNode nRaw, Dir dir, String name) {
        String oName = OpenApiSpec.refName(oRaw);
        String nName = OpenApiSpec.refName(nRaw);
        if (oName != null && oName.equals(nName)) {
            name = oName;
        }
        if (name != null) {
            if (!visited.add(name + "|" + dir)) {
                return;                                   // already compared (also breaks cycles)
            }
            where = "schema " + name;
        }
        JsonNode o = base.resolve(oRaw);
        JsonNode n = head.resolve(nRaw);
        if (o == null || n == null) {
            return;
        }
        String ot = type(o);
        String nt = type(n);
        if (!ot.equals(nt)) {
            breaking(where, "type changed from %s to %s".formatted(ot, nt));
            return;
        }
        if (!o.path("format").asText().equals(n.path("format").asText())) {
            breaking(where, "format changed from '%s' to '%s'".formatted(o.path("format").asText(), n.path("format").asText()));
        }
        enums(where, o, n, dir);
        if (dir == Dir.REQUEST) {
            constraints(where, o, n);
        }
        if (ot.equals("object")) {
            properties(where, o, n, dir);
        } else if (ot.equals("array")) {
            schema(where + "[]", o.path("items"), n.path("items"), dir, null);
        }
    }

    private void properties(String where, JsonNode o, JsonNode n, Dir dir) {
        Set<String> oReq = strings(o.path("required"));
        Set<String> nReq = strings(n.path("required"));
        o.path("properties").fields().forEachRemaining(e -> {
            String p = e.getKey();
            String at = where + " ." + p;
            JsonNode np = n.path("properties").path(p);
            if (np.isMissingNode()) {
                breaking(at, dir == Dir.REQUEST
                        ? "removed: clients still sending it now get 400 (unknown fields are rejected)"
                        : "removed from the response");
                return;
            }
            if (dir == Dir.REQUEST && !oReq.contains(p) && nReq.contains(p)) {
                breaking(at, "became required");
            } else if (dir == Dir.RESPONSE && oReq.contains(p) && !nReq.contains(p)) {
                breaking(at, "may now be absent from the response");
            } else if (oReq.contains(p) != nReq.contains(p)) {
                compatible(at, nReq.contains(p) ? "now always present" : "became optional");
            }
            schema(at, e.getValue(), np, dir, null);
        });
        n.path("properties").fieldNames().forEachRemaining(p -> {
            if (!o.path("properties").has(p)) {
                if (dir == Dir.REQUEST && nReq.contains(p)) {
                    breaking(where + " ." + p, "new required member");
                } else {
                    compatible(where + " ." + p, dir == Dir.REQUEST ? "new optional member" : "new member");
                }
            }
        });
    }

    private void enums(String where, JsonNode o, JsonNode n, Dir dir) {
        if (!o.has("enum") && !n.has("enum")) {
            return;
        }
        Set<String> ov = strings(o.path("enum"));
        Set<String> nv = strings(n.path("enum"));
        for (String v : ov) {
            if (!nv.contains(v) && !nv.isEmpty()) {
                if (dir == Dir.REQUEST) {
                    breaking(where, "enum value '%s' no longer accepted".formatted(v));
                } else {
                    compatible(where, "enum value '%s' no longer returned".formatted(v));
                }
            }
        }
        for (String v : nv) {
            if (!ov.contains(v) && !ov.isEmpty()) {
                compatible(where, dir == Dir.REQUEST ? "accepts new enum value '%s'".formatted(v)
                        : "may return new enum value '%s' (clients must tolerate unknown values)".formatted(v));
            }
        }
    }

    private void constraints(String where, JsonNode o, JsonNode n) {
        tighter(where, "maxLength", o, n, true);
        tighter(where, "maximum", o, n, true);
        tighter(where, "maxItems", o, n, true);
        tighter(where, "minLength", o, n, false);
        tighter(where, "minimum", o, n, false);
        tighter(where, "minItems", o, n, false);
        String op = o.path("pattern").asText(null);
        String np = n.path("pattern").asText(null);
        if (np != null && !np.equals(op)) {
            breaking(where, "pattern changed from '%s' to '%s'".formatted(op, np));
        }
    }

    /** A max that shrinks (or appears), or a min that grows (or appears), rejects requests that used to pass. */
    private void tighter(String where, String key, JsonNode o, JsonNode n, boolean isMax) {
        if (!n.has(key)) {
            if (o.has(key)) {
                compatible(where, key + " removed");
            }
            return;
        }
        double nv = n.get(key).asDouble();
        if (!o.has(key)) {
            breaking(where, "new %s %s".formatted(key, n.get(key).asText()));
            return;
        }
        double ov = o.get(key).asDouble();
        if (isMax ? nv < ov : nv > ov) {
            breaking(where, "%s tightened from %s to %s".formatted(key, o.get(key).asText(), n.get(key).asText()));
        } else if (nv != ov) {
            compatible(where, "%s relaxed from %s to %s".formatted(key, o.get(key).asText(), n.get(key).asText()));
        }
    }

    private static String type(JsonNode s) {
        String t = s.path("type").asText("");
        if (!t.isEmpty()) {
            return t;
        }
        if (s.has("properties")) {
            return "object";
        }
        if (s.has("items")) {
            return "array";
        }
        return "any";
    }

    private static Set<String> strings(JsonNode array) {
        Set<String> s = new LinkedHashSet<>();
        array.forEach(v -> s.add(v.asText()));
        return s;
    }
}
