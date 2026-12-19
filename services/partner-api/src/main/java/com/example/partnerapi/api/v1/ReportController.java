package com.example.partnerapi.api.v1;

import com.example.partnerapi.api.dto.job.CreateReportRequest;
import com.example.partnerapi.api.dto.job.JobResponse;
import com.example.partnerapi.job.Job;
import com.example.partnerapi.job.JobService;
import com.example.partnerapi.job.JobType;
import com.example.partnerapi.job.OrderReportHandler;
import com.example.partnerapi.security.CurrentPartner;
import com.example.partnerapi.security.Scopes;
import com.example.partnerapi.service.OrderExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.UUID;

/**
 * {@code /v1/reports}: asynchronous order reports.
 *
 * <pre>
 * POST   /v1/reports              → 202 Accepted, Location: /v1/reports/{id}, Retry-After: 2
 * GET    /v1/reports/{id}         → 200 job status (poll until SUCCEEDED / FAILED)
 * GET    /v1/reports/{id}/file    → 200 / 206 text/csv (Range, ETag, Repr-Digest)
 * DELETE /v1/reports/{id}         → 204 (cancels if active, deletes if finished)
 * </pre>
 *
 * <p>Why async: a year of orders can be millions of lines. Generating it inside a request
 * would hit gateway timeouts (often 30–60 s), tie up a request thread, and fail without a way
 * to resume. A job survives client disconnects, can be retried server-side, and its result
 * can be downloaded repeatedly and in ranges.
 */
@RestController
@RequestMapping("/v1/reports")
@Tag(name = "Reports", description = "Generate large order exports asynchronously")
public class ReportController {

    private static final Duration MAX_WINDOW = Duration.ofDays(366);

    private final JobService jobs;

    /** @param jobs job operations */
    public ReportController(JobService jobs) {
        this.jobs = jobs;
    }

    /**
     * @param body      time window and statuses
     * @param partnerId calling partner
     * @return 202 with the job status monitor
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Scopes.HAS_REPORTS_READ)
    @Operation(operationId = "createReport", summary = "Request an order report",
            description = "Queues a CSV of order lines for the window (max 366 days). Poll the `Location` until `status` is SUCCEEDED, then follow `links.download`.")
    @ApiResponse(responseCode = "202", description = "Queued",
            headers = {@Header(name = HttpHeaders.LOCATION, description = "Status monitor URL", schema = @Schema(type = "string", format = "uri")),
                    @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds before the first poll", schema = @Schema(type = "integer"))})
    @ApiResponse(responseCode = "415", ref = "#/components/responses/UnsupportedMediaType")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    @ApiResponse(responseCode = "429", description = "Too many active jobs (`JOB-429-001`); retry after `Retry-After`",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(ref = "#/components/schemas/Problem")))
    public ResponseEntity<JobResponse> create(@Valid @RequestBody CreateReportRequest body, @CurrentPartner String partnerId) {
        new OrderExportService.Filter(body.createdFrom(), body.createdTo(), body.status()).requireWindow(MAX_WINDOW);
        Job job = jobs.submit(partnerId, JobType.ORDER_REPORT,
                new OrderReportHandler.Params(body.createdFrom(), body.createdTo(), body.status()), j -> { });
        return JobResponses.accepted(jobs.toResponse(job));
    }

    /**
     * @param id        report id
     * @param partnerId calling partner
     * @return job status
     */
    @GetMapping(path = "/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Scopes.HAS_REPORTS_READ)
    @Operation(operationId = "getReport", summary = "Get report status")
    @ApiResponse(responseCode = "200", description = "Status; `Retry-After` is present while QUEUED/RUNNING")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public ResponseEntity<JobResponse> get(@PathVariable UUID id, @CurrentPartner String partnerId) {
        return JobResponses.status(jobs.toResponse(jobs.get(partnerId, JobType.ORDER_REPORT, id)));
    }

    /**
     * Downloads the report. Supports {@code Range} (resume / parallel download),
     * {@code If-None-Match}, and carries {@code Repr-Digest} for integrity checking.
     *
     * @param id        report id
     * @param partnerId calling partner
     * @return the CSV
     */
    @GetMapping(path = "/{id}/file", produces = "text/csv")
    @PreAuthorize(Scopes.HAS_REPORTS_READ)
    @Operation(operationId = "downloadReport", summary = "Download a finished report",
            description = "Supports `Range: bytes=...` (206 Partial Content) to resume interrupted downloads. "
                    + "`Repr-Digest` (RFC 9530) is the SHA-256 of the whole file.")
    @ApiResponse(responseCode = "200", description = "The CSV",
            content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")),
            headers = {@Header(name = HttpHeaders.CONTENT_DISPOSITION, schema = @Schema(type = "string")),
                    @Header(name = "Repr-Digest", schema = @Schema(type = "string")),
                    @Header(name = HttpHeaders.ACCEPT_RANGES, schema = @Schema(type = "string", example = "bytes"))})
    @ApiResponse(responseCode = "206", description = "Requested byte range")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "409", description = "Not finished yet (`JOB-409-001`)",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(ref = "#/components/schemas/Problem")))
    @ApiResponse(responseCode = "410", description = "Result expired (`JOB-410-001`)",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(ref = "#/components/schemas/Problem")))
    public ResponseEntity<Resource> download(@PathVariable UUID id, @CurrentPartner String partnerId) {
        JobService.Download d = jobs.download(partnerId, JobType.ORDER_REPORT, id);
        Job job = d.job();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(job.getResultContentType()))
                // Server-generated ASCII name: plain filename="..." (a charset would make Spring emit
                // RFC 2047 "=?UTF-8?Q?...?=", which RFC 6266 forbids in filename).
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(job.getResultFilename()).build().toString())
                .header("Repr-Digest", "sha-256=:" + job.getResultDigest() + ":")
                .eTag("\"" + job.getPublicId() + "\"")              // the file never changes
                .lastModified(job.getFinishedAt())
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .body(d.resource());
    }

    /**
     * @param id        report id
     * @param partnerId calling partner
     * @return 204
     */
    @DeleteMapping("/{id}")
    @PreAuthorize(Scopes.HAS_REPORTS_READ)
    @Operation(operationId = "deleteReport", summary = "Cancel or delete a report",
            description = "Cancels a QUEUED/RUNNING report, or deletes a finished one and its file.")
    @ApiResponse(responseCode = "204", description = "Cancelled or deleted")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public ResponseEntity<Void> delete(@PathVariable UUID id, @CurrentPartner String partnerId) {
        jobs.cancelOrDelete(partnerId, JobType.ORDER_REPORT, id);
        return ResponseEntity.noContent().build();
    }
}
