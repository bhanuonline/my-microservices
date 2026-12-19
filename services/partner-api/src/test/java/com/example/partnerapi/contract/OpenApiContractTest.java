package com.example.partnerapi.contract;

import io.swagger.v3.oas.annotations.Operation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The contract gate, for every public version. {@code contract/public-v1.json} and
 * {@code contract/public-v2.json} are the <b>approved</b> contracts; this test generates the
 * current documents from the code and, for each:
 * <ol>
 *   <li>lints it against the style guide ({@link ApiLinter});</li>
 *   <li>diffs it against the approved contract ({@link ContractDiff}):
 *     <ul>
 *       <li>breaking change → fails, always;</li>
 *       <li>compatible change → fails until approved with {@code mvn test -Dcontract.update=true},
 *           which rewrites the snapshot and appends to {@code contract/CHANGELOG.md}. The snapshot
 *           diff then shows up in code review: nobody changes the public API by accident.</li>
 *     </ul>
 *   </li>
 * </ol>
 * v1 and v2 are separate contracts: a v2 change never needs v1 approval, and v1 stays frozen
 * apart from compatible additions (and deprecations) while partners migrate.
 * The generated documents are also written to {@code target/openapi/<group>.json} for CI tools.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpenApiContractTest {

    /** Every public contract under the gate. */
    static final List<String> GROUPS = List.of("public-v1", "public-v2");
    static final Path CHANGELOG = Path.of("contract/CHANGELOG.md");

    @Autowired MockMvc mvc;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    final Map<String, OpenApiSpec> current = new LinkedHashMap<>();

    static Path baseline(String group) {
        return Path.of("contract/" + group + ".json");
    }

    @BeforeAll
    void generate() throws Exception {
        for (String group : GROUPS) {
            String json = mvc.perform(get("/v3/api-docs/" + group)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            OpenApiSpec spec = OpenApiSpec.parse(json);
            current.put(group, spec);
            Path generated = Path.of("target/openapi/" + group + ".json");
            Files.createDirectories(generated.getParent());
            Files.writeString(generated, spec.pretty());
        }
    }

    @ParameterizedTest(name = "{0} follows the style guide")
    @ValueSource(strings = {"public-v1", "public-v2"})
    void followsTheStyleGuide(String group) {
        List<ApiLinter.Violation> violations = ApiLinter.lint(current.get(group));
        assertThat(violations).as(() -> group + " API style violations:\n  " + violations.stream().map(Object::toString)
                .collect(Collectors.joining("\n  "))).isEmpty();
    }

    @Test
    void everyPublicGroupIsUnderTheGate() {
        assertThat(GROUPS).containsExactly("public-v1", "public-v2");
        GROUPS.forEach(g -> assertThat(current.get(g).operations()).as(g + " has operations").isNotEmpty());
    }

    @Test
    void everyOperationNamesItsOperationId() {
        List<String> missing = mappings.getHandlerMethods().values().stream()
                .map(HandlerMethod::getMethod)
                .filter(m -> m.getDeclaringClass().getPackageName().startsWith("com.example.partnerapi.api"))
                .filter(m -> {
                    Operation op = m.getAnnotation(Operation.class);
                    return op == null || op.operationId().isBlank();
                })
                .map(m -> m.getDeclaringClass().getSimpleName() + "." + m.getName())
                .toList();
        assertThat(missing).as("@Operation(operationId = …) is part of the contract (SDK method names)").isEmpty();
    }

    @ParameterizedTest(name = "{0} is compatible with its approved contract")
    @ValueSource(strings = {"public-v1", "public-v2"})
    void isCompatibleWithTheApprovedContract(String group) throws Exception {
        boolean update = Boolean.getBoolean("contract.update");
        String acceptBreaking = System.getProperty("contract.acceptBreaking");
        Path baseline = baseline(group);
        OpenApiSpec spec = current.get(group);
        if (!Files.exists(baseline)) {
            if (!update) {
                fail("No approved contract at %s. Create it with: mvn test -Dcontract.update=true", baseline);
            }
            approve(group, spec, List.of(), "Initial contract");
            return;
        }
        OpenApiSpec approved = OpenApiSpec.parse(Files.readString(baseline));
        List<ContractDiff.Change> changes = ContractDiff.compare(approved, spec);
        List<ContractDiff.Change> breaking = changes.stream().filter(c -> c.kind() == ContractDiff.Kind.BREAKING).toList();
        if (changes.isEmpty()) {
            return;
        }
        if (!breaking.isEmpty() && acceptBreaking == null) {
            fail("""
                    %d BREAKING change(s) to the %s contract:
                      %s

                    Partners' integrations would fail. Make the change compatible (optional members, new
                    endpoints), or ship it in the next major version (style guide §2). Only for an unreleased API:
                      mvn test -Dcontract.update=true -Dcontract.acceptBreaking="<reason>"
                    """.formatted(breaking.size(), group, list(breaking)));
        }
        if (!update) {
            fail("""
                    The %s contract changed (all compatible):
                      %s

                    Review, then approve (updates %s and %s):
                      mvn test -Dcontract.update=true
                    """.formatted(group, list(changes), baseline, CHANGELOG));
        }
        approve(group, spec, changes, acceptBreaking);
    }

    private synchronized void approve(String group, OpenApiSpec spec, List<ContractDiff.Change> changes, String reason) throws Exception {
        Path baseline = baseline(group);
        Files.createDirectories(baseline.getParent());
        Files.writeString(baseline, spec.pretty());
        StringBuilder entry = new StringBuilder("\n## ").append(LocalDate.now()).append(" · ").append(group).append('\n');
        if (changes.isEmpty()) {
            entry.append("\n").append(reason).append(".\n");
        } else {
            List<ContractDiff.Change> breaking = changes.stream().filter(c -> c.kind() == ContractDiff.Kind.BREAKING).toList();
            if (!breaking.isEmpty()) {
                entry.append("\n### ⚠ Breaking (").append(reason).append(")\n\n");
                breaking.forEach(c -> entry.append("- `").append(c.where()).append("`: ").append(c.what()).append('\n'));
            }
            List<ContractDiff.Change> compatible = changes.stream().filter(c -> c.kind() == ContractDiff.Kind.COMPATIBLE).toList();
            if (!compatible.isEmpty()) {
                entry.append("\n### Changes\n\n");
                compatible.forEach(c -> entry.append("- `").append(c.where()).append("`: ").append(c.what()).append('\n'));
            }
        }
        String header = "# Public API changelog\n\nGenerated by `OpenApiContractTest` when a contract change is approved. Newest last.\n";
        String existing = Files.exists(CHANGELOG) ? Files.readString(CHANGELOG) : header;
        Files.writeString(CHANGELOG, existing + entry);
    }

    private static String list(List<ContractDiff.Change> changes) {
        return changes.stream().map(c -> (c.kind() == ContractDiff.Kind.BREAKING ? "✗ " : "+ ") + c)
                .collect(Collectors.joining("\n  "));
    }
}
