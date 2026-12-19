package com.example.partnerapi.job;

import com.example.partnerapi.csv.CsvWriter;
import com.example.partnerapi.domain.Order;
import com.example.partnerapi.domain.OrderStatus;
import com.example.partnerapi.service.OrderExportService;
import org.springframework.stereotype.Component;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;

/**
 * Generates the order-lines CSV of {@code POST /v1/reports}.
 *
 * <p>The file is hashed while it is written (SHA-256), and the digest is served as
 * {@code Repr-Digest} (RFC 9530) so clients can verify a download, including one assembled
 * from several Range requests.
 */
@Component
public class OrderReportHandler implements JobHandler {

    /**
     * Stored parameters.
     *
     * @param createdFrom inclusive lower bound
     * @param createdTo   exclusive upper bound
     * @param status      statuses; empty = all
     */
    public record Params(Instant createdFrom, Instant createdTo, List<OrderStatus> status) {
    }

    private final OrderExportService export;
    private final JobFileStore store;

    /**
     * @param export chunked order reader
     * @param store  result storage
     */
    public OrderReportHandler(OrderExportService export, JobFileStore store) {
        this.export = export;
        this.store = store;
    }

    @Override
    public JobType type() {
        return JobType.ORDER_REPORT;
    }

    @Override
    public Outcome run(JobContext ctx) throws Exception {
        Job job = ctx.job();
        Params p = ctx.params(Params.class);
        OrderExportService.Filter filter = new OrderExportService.Filter(p.createdFrom(), p.createdTo(), p.status());
        int total = (int) export.count(job.getOwnerId(), filter);
        ctx.progress(0, total);

        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        int[] done = {0};
        String name = JobFileStore.resultName(job.getPublicId());
        long size = store.writeAtomically(name, raw -> {
            Writer w = new BufferedWriter(new OutputStreamWriter(new DigestOutputStream(raw, sha), StandardCharsets.UTF_8));
            CsvWriter csv = new CsvWriter(w);
            csv.row(OrderExportService.CSV_HEADER);
            export.forEachChunk(job.getOwnerId(), filter, chunk -> {
                for (Order o : chunk) {
                    for (List<Object> row : OrderExportService.csvRows(o)) {
                        csv.row(row);
                    }
                }
            }, visited -> {
                done[0] = visited;
                ctx.progress(visited, total);            // heartbeat + cancellation point
            });
            w.flush();
        });
        String filename = "orders-%s_%s.csv".formatted(p.createdFrom().atZone(ZoneOffset.UTC).toLocalDate(),
                p.createdTo().atZone(ZoneOffset.UTC).toLocalDate());
        return new Outcome(null, new ResultFile(name, size, Base64.getEncoder().encodeToString(sha.digest()),
                "text/csv;charset=UTF-8", filename), done[0]);
    }
}
