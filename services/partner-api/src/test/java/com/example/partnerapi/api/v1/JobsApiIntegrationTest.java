package com.example.partnerapi.api.v1;

import com.example.partnerapi.job.JobWorker;
import com.example.partnerapi.support.TestTokens;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract tests for asynchronous jobs (reports, product imports) and the streaming export.
 * The background poller is disabled in tests; each test runs the queue with
 * {@link JobWorker#drain()} so job state is deterministic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestTokens.class, JobsApiIntegrationTest.AsAcme.class})
class JobsApiIntegrationTest {

    /** Default caller: ACME with every scope. */
    @TestConfiguration
    static class AsAcme {
        @Bean
        MockMvcBuilderCustomizer acmeAllScopes() {
            return builder -> builder.defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(
                    TestTokens.ACME, "products.read products.write orders.read orders.write reports.read")));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JobWorker worker;
    @Autowired JdbcTemplate jdbc;

    // ------------------------------------------------------------------ helpers

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private static String sku() {
        return "J-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private String product(String name) throws Exception {
        MvcResult r = mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content("""
                        {"sku":"%s","name":%s,"category":"TOOLS","price":{"amount":"12.50","currency":"INR"},
                         "stockQuantity":100,"status":"ACTIVE"}""".formatted(sku(), json.writeValueAsString(name))))
                .andExpect(status().isCreated()).andReturn();
        return body(r).get("id").asText();
    }

    private void order(String productId, int qty) throws Exception {
        mvc.perform(post("/v1/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"shippingAddress":{"recipient":"A","line1":"B","city":"C","postalCode":"560001","country":"IN"},
                                 "items":[{"productId":"%s","quantity":%d}]}""".formatted(productId, qty)))
                .andExpect(status().isCreated());
    }

    private static String reportBody(Instant from, Instant to) {
        return "{\"createdFrom\":\"%s\",\"createdTo\":\"%s\"}".formatted(from, to);
    }

    private ResultActions requestReport(Instant from, Instant to) throws Exception {
        return mvc.perform(post("/v1/reports").contentType(MediaType.APPLICATION_JSON).content(reportBody(from, to)));
    }

    /** Requests a report for a window around now, returns its status URL (path only). */
    private String newReport() throws Exception {
        MvcResult r = requestReport(Instant.now().minus(1, ChronoUnit.HOURS), Instant.now().plus(1, ChronoUnit.HOURS))
                .andExpect(status().isAccepted()).andReturn();
        return path(r.getResponse().getHeader(HttpHeaders.LOCATION));
    }

    private static String path(String url) {
        return url.replace("http://localhost", "");
    }

    private JsonNode job(String path) throws Exception {
        return body(mvc.perform(get(path)).andExpect(status().isOk()).andReturn());
    }

    private static MockMultipartFile csv(String content) {
        return new MockMultipartFile("file", "products.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8));
    }

    private ResultActions upload(MockMultipartFile file, boolean dryRun) throws Exception {
        return mvc.perform(multipart("/v1/products/imports").file(file).param("dryRun", String.valueOf(dryRun)));
    }

    private static final String HEADER = "sku,name,category,price_amount,price_currency,stock_quantity,description,status\n";

    // ------------------------------------------------------------------ reports

    @Nested
    @DisplayName("Reports (202 + polling + download)")
    class Reports {

        @Test
        void fullLifecycleWithDigestRangeAndCsvInjectionGuard() throws Exception {
            Instant from = Instant.now().minusMillis(1);
            String p = product("=HYPERLINK(\"http://evil.example\",\"Click\")");
            order(p, 1);
            order(p, 2);
            Instant to = Instant.now().plus(1, ChronoUnit.MINUTES);

            MvcResult accepted = requestReport(from, to)
                    .andExpect(status().isAccepted())
                    .andExpect(header().string(HttpHeaders.LOCATION, startsWith("http://localhost/v1/reports/")))
                    .andExpect(header().string(HttpHeaders.RETRY_AFTER, "2"))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                    .andExpect(jsonPath("$.status").value("QUEUED"))
                    .andExpect(jsonPath("$.type").value("ORDER_REPORT"))
                    .andReturn();
            String self = path(accepted.getResponse().getHeader(HttpHeaders.LOCATION));

            mvc.perform(get(self)).andExpect(header().string(HttpHeaders.RETRY_AFTER, "2"))
                    .andExpect(jsonPath("$.links.download").doesNotExist());
            mvc.perform(get(self + "/file"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("JOB-409-001"));

            assertThat(worker.drain()).isGreaterThanOrEqualTo(1);

            MvcResult done = mvc.perform(get(self))
                    .andExpect(status().isOk())
                    .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER))
                    .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                    .andExpect(jsonPath("$.progress.done").value(2))
                    .andExpect(jsonPath("$.progress.percent").value(100))
                    .andExpect(jsonPath("$.file.contentType").value("text/csv;charset=UTF-8"))
                    .andExpect(jsonPath("$.file.filename").value(startsWith("orders-")))
                    .andExpect(jsonPath("$.links.download").value(startsWith("http://localhost/v1/reports/")))
                    .andExpect(jsonPath("$.expiresAt").exists())
                    .andReturn();
            String digest = body(done).at("/file/digest").asText();

            MvcResult file = mvc.perform(get(self + "/file"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8"))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.matchesPattern(
                            "attachment; filename=\"orders-\\d{4}-\\d{2}-\\d{2}_\\d{4}-\\d{2}-\\d{2}\\.csv\"")))
                    .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                    .andExpect(header().string("Repr-Digest", digest))
                    .andExpect(header().exists(HttpHeaders.ETAG))
                    .andReturn();
            byte[] bytes = file.getResponse().getContentAsByteArray();
            String sha = "sha-256=:" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes)) + ":";
            assertThat(sha).isEqualTo(digest);

            String csv = new String(bytes, StandardCharsets.UTF_8);
            String[] lines = csv.split("\r\n");
            assertThat(lines).hasSize(3);
            assertThat(lines[0]).isEqualTo(String.join(",", com.example.partnerapi.service.OrderExportService.CSV_HEADER));
            assertThat(csv).contains("\"'=HYPERLINK(\"\"http://evil.example\"\",\"\"Click\"\")\"")   // neutralised + quoted
                    .doesNotContain(",=HYPERLINK");

            mvc.perform(get(self + "/file").header(HttpHeaders.RANGE, "bytes=0-8"))
                    .andExpect(status().isPartialContent())
                    .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-8/" + bytes.length))
                    .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo("order_id,"));

            String etag = file.getResponse().getHeader(HttpHeaders.ETAG);
            mvc.perform(get(self + "/file").header(HttpHeaders.IF_NONE_MATCH, etag))
                    .andExpect(status().isNotModified());
        }

        @Test
        void windowIsValidatedBeforeQueuing() throws Exception {
            Instant now = Instant.now();
            requestReport(now, now.minusSeconds(60))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("JOB-422-001"));
            requestReport(now.minus(400, ChronoUnit.DAYS), now)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.detail").value(containsString("366 days")));
            mvc.perform(post("/v1/reports").contentType(MediaType.APPLICATION_JSON).content("{\"createdTo\":\"" + now + "\"}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errors[0].field").value("createdFrom"));
        }

        @Test
        void cancelThenDelete() throws Exception {
            String self = newReport();
            mvc.perform(delete(self)).andExpect(status().isNoContent());
            assertThat(job(self).get("status").asText()).isEqualTo("CANCELLED");
            worker.drain();
            assertThat(job(self).get("status").asText()).isEqualTo("CANCELLED");    // never ran
            mvc.perform(get(self + "/file")).andExpect(status().isConflict());
            mvc.perform(delete(self)).andExpect(status().isNoContent());             // finished → deleted
            mvc.perform(get(self)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("JOB-404-001"));
        }

        @Test
        void activeJobsArePerPartnerLimited() throws Exception {
            String quota = "Bearer " + TestTokens.partner("partner-quota", "reports.read");
            String body = reportBody(Instant.now().minusSeconds(60), Instant.now());
            for (int i = 0; i < 3; i++) {
                mvc.perform(post("/v1/reports").header(HttpHeaders.AUTHORIZATION, quota)
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted());
            }
            mvc.perform(post("/v1/reports").header(HttpHeaders.AUTHORIZATION, quota)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().string(HttpHeaders.RETRY_AFTER, "10"))
                    .andExpect(jsonPath("$.errorCode").value("JOB-429-001"));
            worker.drain();
            mvc.perform(post("/v1/reports").header(HttpHeaders.AUTHORIZATION, quota)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted());
        }

        @Test
        void jobsAreScopedByPartnerAndType() throws Exception {
            String self = newReport();
            mvc.perform(get(self).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(TestTokens.GLOBEX, "reports.read")))
                    .andExpect(status().isNotFound());
            String id = self.substring(self.lastIndexOf('/') + 1);
            mvc.perform(get("/v1/products/imports/" + id)).andExpect(status().isNotFound());   // wrong type
        }

        @Test
        void expiredResultsAreGone() throws Exception {
            String self = newReport();
            worker.drain();
            String id = self.substring(self.lastIndexOf('/') + 1);
            jdbc.update("update job set expires_at = ? where public_id = ?",
                    java.sql.Timestamp.from(Instant.now().minusSeconds(1)), id);
            assertThat(worker.expireResults()).isGreaterThanOrEqualTo(1);
            assertThat(job(self).get("status").asText()).isEqualTo("EXPIRED");
            mvc.perform(get(self + "/file"))
                    .andExpect(status().isGone())
                    .andExpect(jsonPath("$.errorCode").value("JOB-410-001"));
        }

        @Test
        void crashedJobsAreRequeuedThenFailedAfterMaxAttempts() throws Exception {
            String self = newReport();
            String id = self.substring(self.lastIndexOf('/') + 1);
            java.sql.Timestamp longAgo = java.sql.Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS));
            // Simulate a worker that claimed the job and died.
            jdbc.update("update job set status = 'RUNNING', attempts = 1, heartbeat_at = ? where public_id = ?", longAgo, id);
            worker.recoverStale();
            assertThat(job(self).get("status").asText()).isEqualTo("QUEUED");
            // Third crash: no attempts left.
            jdbc.update("update job set status = 'RUNNING', attempts = 3, heartbeat_at = ? where public_id = ?", longAgo, id);
            worker.recoverStale();
            JsonNode failed = job(self);
            assertThat(failed.get("status").asText()).isEqualTo("FAILED");
            assertThat(failed.at("/error/errorCode").asText()).isEqualTo("JOB-500-001");
        }

        @Test
        void requiresReportsScope() throws Exception {
            mvc.perform(post("/v1/reports").header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(TestTokens.ACME, "orders.read"))
                            .contentType(MediaType.APPLICATION_JSON).content(reportBody(Instant.now().minusSeconds(5), Instant.now())))
                    .andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ imports

    @Nested
    @DisplayName("Product imports (multipart upload)")
    class Imports {

        @Test
        void validRowsAreCreatedAndBadRowsReportedByLine() throws Exception {
            String tag = sku();
            String content = HEADER
                    + tag + "-A,Import A " + tag + ",TOOLS,10.00,INR,5,,ACTIVE\n"
                    + tag + "-B,Import B " + tag + ",TOOLS,ten,INR,5,,ACTIVE\n"
                    + tag + "-C,Import C " + tag + ",TOOLS,7.25,INR,0,\"Multi-line,\nwith comma\",DRAFT\n";
            MvcResult r = upload(csv(content), false)
                    .andExpect(status().isAccepted())
                    .andExpect(header().string(HttpHeaders.LOCATION, startsWith("http://localhost/v1/products/imports/")))
                    .andExpect(jsonPath("$.type").value("PRODUCT_IMPORT"))
                    .andReturn();
            String self = path(r.getResponse().getHeader(HttpHeaders.LOCATION));
            worker.drain();
            mvc.perform(get(self))
                    .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                    .andExpect(jsonPath("$.result.total").value(3))
                    .andExpect(jsonPath("$.result.created").value(2))
                    .andExpect(jsonPath("$.result.failed").value(1))
                    .andExpect(jsonPath("$.result.errors[0].line").value(3))
                    .andExpect(jsonPath("$.result.errors[0].field").value("price.amount"))
                    .andExpect(jsonPath("$.result.errors[0].errorCode").value("GEN-422-001"))
                    .andExpect(jsonPath("$.links.download").doesNotExist());
            mvc.perform(get("/v1/products?q=" + tag))
                    .andExpect(jsonPath("$.data.length()").value(2));
        }

        @Test
        void dryRunCreatesNothingAndFlagsDuplicates() throws Exception {
            String tag = sku();
            String content = HEADER
                    + tag + ",Dry " + tag + ",TOOLS,1.00,INR,1,,ACTIVE\n"
                    + tag + ",Dry again " + tag + ",TOOLS,1.00,INR,1,,ACTIVE\n"
                    + tag + "-X,Dry X " + tag + ",tools,1.00,INR,1,,ACTIVE\n";
            String self = path(upload(csv(content), true).andExpect(status().isAccepted()).andReturn()
                    .getResponse().getHeader(HttpHeaders.LOCATION));
            worker.drain();
            mvc.perform(get(self))
                    .andExpect(jsonPath("$.result.dryRun").value(true))
                    .andExpect(jsonPath("$.result.created").value(0))
                    .andExpect(jsonPath("$.result.valid").value(1))
                    .andExpect(jsonPath("$.result.errors[0].line").value(3))
                    .andExpect(jsonPath("$.result.errors[0].errorCode").value("PRD-409-001"))
                    .andExpect(jsonPath("$.result.errors[1].field").value("category"));
            mvc.perform(get("/v1/products?q=" + tag)).andExpect(jsonPath("$.data.length()").value(0));
        }

        @Test
        void badHeaderIsRejectedSynchronously() throws Exception {
            upload(csv("sku,name,category,price_currency,stock_quantity,colour\nA,B,C,INR,1,red\n"), false)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("IMP-422-001"))
                    .andExpect(jsonPath("$.errors[?(@.message =~ /.*unknown column 'colour'.*/)]").exists())
                    .andExpect(jsonPath("$.errors[?(@.message =~ /.*missing required column 'price_amount'.*/)]").exists());
        }

        @Test
        void declaredTypeAndExtensionMustBeCsv() throws Exception {
            upload(new MockMultipartFile("file", "p.csv", "application/pdf", "x".getBytes()), false)
                    .andExpect(status().isUnsupportedMediaType());
            upload(new MockMultipartFile("file", "p.xlsx", "text/csv", "x".getBytes()), false)
                    .andExpect(status().isUnsupportedMediaType());
        }

        @Test
        void binaryContentIsRejected() throws Exception {
            byte[] notUtf8 = {(byte) 0x50, (byte) 0x4B, (byte) 0x03, (byte) 0x04, (byte) 0xC3, (byte) 0x28};
            upload(new MockMultipartFile("file", "p.csv", "text/csv", notUtf8), false)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("IMP-422-002"));
        }

        @Test
        void malformedCsvIsRejectedWithLineNumber() throws Exception {
            upload(csv(HEADER + "A,\"unterminated,TOOLS,1,INR,1,,\n"), false)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.detail").value(containsString("line 2")));
        }

        @Test
        void oversizeFileIs413() throws Exception {
            byte[] big = new byte[5 * 1024 * 1024 + 1];
            java.util.Arrays.fill(big, (byte) 'a');
            upload(new MockMultipartFile("file", "p.csv", "text/csv", big), false)
                    .andExpect(status().isPayloadTooLarge())
                    .andExpect(jsonPath("$.errorCode").value("GEN-413-001"));
        }

        @Test
        void rowLimitIsEnforced() throws Exception {
            StringBuilder sb = new StringBuilder(HEADER);
            for (int i = 0; i < 10_001; i++) {
                sb.append("S").append(i).append(",N,TOOLS,1,INR,1,,\n");
            }
            upload(csv(sb.toString()), false)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("IMP-422-003"));
        }

        @Test
        void missingPartAndWrongRequestTypeAreRejected() throws Exception {
            mvc.perform(multipart("/v1/products/imports"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("file"));
            mvc.perform(post("/v1/products/imports").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnsupportedMediaType());
        }

        @Test
        void requiresProductsWrite() throws Exception {
            mvc.perform(multipart("/v1/products/imports").file(csv(HEADER))
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(TestTokens.ACME, "products.read")))
                    .andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ streaming export

    @Nested
    @DisplayName("Streaming export")
    class Export {

        private String exportUrl(Instant from, Instant to) {
            return "/v1/orders/export?createdFrom=" + from + "&createdTo=" + to;
        }

        @Test
        void streamsCsv() throws Exception {
            Instant from = Instant.now().minusMillis(1);
            String p = product("Streamed");
            order(p, 1);
            order(p, 3);
            MvcResult started = mvc.perform(get(exportUrl(from, Instant.now().plusSeconds(60))).accept("text/csv"))
                    .andExpect(request().asyncStarted()).andReturn();
            MvcResult r = mvc.perform(asyncDispatch(started))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8"))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"orders-export.csv\""))
                    .andReturn();
            String[] lines = r.getResponse().getContentAsString().split("\r\n");
            assertThat(lines).hasSize(3);
            assertThat(lines[0]).startsWith("order_id,");
        }

        @Test
        void streamsNdjsonWhenPreferred() throws Exception {
            Instant from = Instant.now().minusMillis(1);
            order(product("Nd"), 1);
            MvcResult started = mvc.perform(get(exportUrl(from, Instant.now().plusSeconds(60)))
                            .header(HttpHeaders.ACCEPT, "text/csv;q=0.5, application/x-ndjson"))
                    .andExpect(request().asyncStarted()).andReturn();
            String body = mvc.perform(asyncDispatch(started))
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/x-ndjson;charset=UTF-8"))
                    .andReturn().getResponse().getContentAsString();
            String[] lines = body.split("\n");
            assertThat(lines).hasSize(1);
            assertThat(json.readTree(lines[0]).get("status").asText()).isEqualTo("PLACED");
        }

        @Test
        void windowIsLimitedAndCheckedBeforeStreaming() throws Exception {
            Instant now = Instant.now();
            mvc.perform(get(exportUrl(now.minus(40, ChronoUnit.DAYS), now)).accept("text/csv"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("JOB-422-001"));
            mvc.perform(get("/v1/orders/export?createdTo=" + now).accept("text/csv"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void unsupportedAcceptIs406() throws Exception {
            Instant now = Instant.now();
            mvc.perform(get(exportUrl(now.minusSeconds(60), now)).accept("application/pdf"))
                    .andExpect(status().isNotAcceptable());
        }
    }
}
