package com.example.partnerapi.api.v2;

import com.example.partnerapi.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Parallel conditional writes with the same ETag: exactly one wins and every other one gets
 * {@code 412 GEN-412-001}, whether it lost at the If-Match check or later at commit (where JPA's
 * optimistic lock catches it). Before the fix, commit-time losers got {@code 409 GEN-409-001},
 * so clients saw two different answers to the same situation (found by the k6 races scenario).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokens.class)
class ConcurrentPatchTest {

    @Autowired MockMvc mvc;

    private String bearer() {
        return "Bearer " + TestTokens.partner(TestTokens.ACME, "products.read products.write");
    }

    @Test
    void oneWriterWinsTheRestGet412() throws Exception {
        String sku = "RACE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        MvcResult created = mvc.perform(post("/v2/products").header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"sku":"%s","name":"Race","category":"TOOLS","price":{"amountMinor":100,"currency":"INR"},
                         "stockQuantity":5,"status":"ACTIVE"}""".formatted(sku))).andReturn();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String location = created.getResponse().getHeader(HttpHeaders.LOCATION);
        String path = location.substring(location.indexOf("/v2/"));
        String etag = created.getResponse().getHeader(HttpHeaders.ETAG);

        int writers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(writers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcResult>> results = new ArrayList<>();
        for (int i = 0; i < writers; i++) {
            int stock = 1000 + i;                               // distinct values: no write is a no-op
            results.add(pool.submit(() -> {
                start.await();
                return mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, bearer())
                        .header(HttpHeaders.IF_MATCH, etag)
                        .contentType("application/merge-patch+json").content("{\"stockQuantity\":" + stock + "}")).andReturn();
            }));
        }
        start.countDown();
        List<MvcResult> done = new ArrayList<>();
        for (Future<MvcResult> f : results) {
            done.add(f.get());
        }
        pool.shutdown();

        Map<Integer, Long> byStatus = done.stream().map(r -> r.getResponse().getStatus())
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        assertThat(byStatus).containsOnlyKeys(200, 412).containsEntry(200, 1L);
        assertThat(done).filteredOn(r -> r.getResponse().getStatus() == 412)
                .allSatisfy(r -> assertThat(r.getResponse().getContentAsString()).contains("GEN-412-001"));

        // The winner's value is what's stored, and the version moved exactly once.
        MvcResult after = mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer())).andReturn();
        assertThat(after.getResponse().getHeader(HttpHeaders.ETAG)).isNotEqualTo(etag);
        MvcResult winner = done.stream().filter(r -> r.getResponse().getStatus() == 200).findFirst().orElseThrow();
        assertThat(after.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo(winner.getResponse().getHeader(HttpHeaders.ETAG));
    }
}
