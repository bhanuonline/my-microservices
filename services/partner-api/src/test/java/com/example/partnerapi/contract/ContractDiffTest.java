package com.example.partnerapi.contract;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The compatibility rules, one by one, on small hand-written documents. */
class ContractDiffTest {

    /** A one-operation spec: POST /v1/things with the given request and response schemas. */
    private static OpenApiSpec spec(String request, String response, String extra) {
        return OpenApiSpec.parse("""
                {"openapi":"3.0.1","paths":{"/v1/things":{"post":{"operationId":"createThing",%s
                  "requestBody":{"required":true,"content":{"application/json":{"schema":%s}}},
                  "responses":{"201":{"description":"ok","headers":{"Location":{"schema":{"type":"string"}}},
                    "content":{"application/json":{"schema":%s}}}}}}},
                 "components":{"schemas":{}}}""".formatted(extra, request, response));
    }

    private static final String REQ = """
            {"type":"object","required":["name"],"properties":{
              "name":{"type":"string","maxLength":50},"color":{"type":"string","enum":["RED","BLUE"]}}}""";
    private static final String RES = """
            {"type":"object","required":["id"],"properties":{"id":{"type":"string"},"name":{"type":"string"}}}""";

    private static List<String> breaking(OpenApiSpec a, OpenApiSpec b) {
        return ContractDiff.compare(a, b).stream().filter(c -> c.kind() == ContractDiff.Kind.BREAKING).map(Object::toString).toList();
    }

    private static List<String> compatible(OpenApiSpec a, OpenApiSpec b) {
        return ContractDiff.compare(a, b).stream().filter(c -> c.kind() == ContractDiff.Kind.COMPATIBLE).map(Object::toString).toList();
    }

    private final OpenApiSpec base = spec(REQ, RES, "");

    @Test
    void identicalDocumentsHaveNoChanges() {
        assertThat(ContractDiff.compare(base, spec(REQ, RES, ""))).isEmpty();
    }

    @Test
    void requestRules() {
        // new optional member: compatible; new required member: breaking
        assertThat(compatible(base, spec(REQ.replace("\"color\"", "\"size\":{\"type\":\"integer\"},\"color\""), RES, "")))
                .anyMatch(s -> s.contains(".size: new optional member"));
        assertThat(breaking(base, spec(REQ.replace("[\"name\"]", "[\"name\",\"color\"]"), RES, "")))
                .anyMatch(s -> s.contains(".color: became required"));
        // removed member: breaking, because unknown fields are rejected
        assertThat(breaking(base, spec(REQ.replace(",\"color\":{\"type\":\"string\",\"enum\":[\"RED\",\"BLUE\"]}", ""), RES, "")))
                .anyMatch(s -> s.contains(".color: removed"));
        // tighter constraint: breaking; looser: compatible
        assertThat(breaking(base, spec(REQ.replace("50", "20"), RES, ""))).anyMatch(s -> s.contains("maxLength tightened from 50 to 20"));
        assertThat(compatible(base, spec(REQ.replace("50", "80"), RES, ""))).anyMatch(s -> s.contains("maxLength relaxed"));
        // enum value removed from a request: breaking; added: compatible
        assertThat(breaking(base, spec(REQ.replace("\"RED\",\"BLUE\"", "\"RED\""), RES, ""))).anyMatch(s -> s.contains("'BLUE' no longer accepted"));
        assertThat(compatible(base, spec(REQ.replace("\"RED\",\"BLUE\"", "\"RED\",\"BLUE\",\"GREEN\""), RES, ""))).isNotEmpty();
        // type change: breaking
        assertThat(breaking(base, spec(REQ.replace("\"name\":{\"type\":\"string\"", "\"name\":{\"type\":\"integer\""), RES, "")))
                .anyMatch(s -> s.contains("type changed from string to integer"));
    }

    @Test
    void responseRulesAreTheMirrorImage() {
        // new member in a response: compatible (clients ignore unknown members)
        assertThat(breaking(base, spec(REQ, RES.replace("\"name\":{\"type\":\"string\"}", "\"name\":{\"type\":\"string\"},\"extra\":{\"type\":\"string\"}"), "")))
                .isEmpty();
        // removed member: breaking
        assertThat(breaking(base, spec(REQ, RES.replace(",\"name\":{\"type\":\"string\"}", ""), "")))
                .anyMatch(s -> s.contains(".name: removed from the response"));
        // required → optional in a response: breaking (it may now be missing)
        assertThat(breaking(base, spec(REQ, RES.replace("\"required\":[\"id\"],", ""), "")))
                .anyMatch(s -> s.contains(".id: may now be absent"));
        // constraints are not checked on responses
        assertThat(breaking(base, spec(REQ, RES.replace("\"id\":{\"type\":\"string\"}", "\"id\":{\"type\":\"string\",\"maxLength\":5}"), "")))
                .isEmpty();
    }

    @Test
    void operationRules() {
        OpenApiSpec renamed = OpenApiSpec.parse(base.pretty().replace("createThing", "makeThing"));
        assertThat(breaking(base, renamed)).anyMatch(s -> s.contains("operationId changed"));

        OpenApiSpec scoped = spec(REQ, RES, "\"security\":[{\"oauth2\":[\"things.write\"]}],");
        assertThat(breaking(base, scoped)).anyMatch(s -> s.contains("now requires scope 'things.write'"));

        OpenApiSpec noLocation = OpenApiSpec.parse(base.pretty().replace("\"Location\"", "\"X-Other\""));
        assertThat(breaking(base, noLocation)).anyMatch(s -> s.contains("no longer sends header Location"));

        OpenApiSpec newParam = spec(REQ, RES, "\"parameters\":[{\"in\":\"header\",\"name\":\"Idempotency-Key\",\"required\":true,\"schema\":{\"type\":\"string\"}}],");
        assertThat(breaking(base, newParam)).anyMatch(s -> s.contains("new required header parameter 'Idempotency-Key'"));

        OpenApiSpec gone = OpenApiSpec.parse("{\"openapi\":\"3.0.1\",\"paths\":{},\"components\":{\"schemas\":{}}}");
        assertThat(breaking(base, gone)).containsExactly("POST /v1/things: operation removed");
        assertThat(compatible(gone, base)).containsExactly("POST /v1/things: operation added");
    }

    @Test
    void documentationOnlyChangesStillNeedApproval() {
        OpenApiSpec described = OpenApiSpec.parse(base.pretty().replace("\"description\" : \"ok\"", "\"description\" : \"Created\""));
        assertThat(ContractDiff.compare(base, described)).singleElement()
                .satisfies(c -> assertThat(c.what()).contains("documentation changed"));
    }
}
