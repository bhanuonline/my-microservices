package com.example.partnerapi.api.v1;

import com.example.partnerapi.api.dto.job.ImportResult;
import com.example.partnerapi.api.dto.job.JobResponse;
import com.example.partnerapi.job.JobService;
import com.example.partnerapi.job.JobType;
import com.example.partnerapi.job.ProductImportService;
import com.example.partnerapi.security.CurrentPartner;
import com.example.partnerapi.security.Scopes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/**
 * {@code /v1/products/imports}: bulk product creation from a CSV upload.
 *
 * <pre>
 * POST   /v1/products/imports   multipart/form-data: file=@products.csv [, dryRun=true]
 *                               → 202 Accepted, Location: /v1/products/imports/{id}
 * GET    /v1/products/imports/{id}  → 200 status; when SUCCEEDED, `result` = {@link ImportResult}
 * DELETE /v1/products/imports/{id}  → 204
 * </pre>
 */
@RestController
@RequestMapping(path = "/v1/products/imports", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Product imports", description = "Create many products from a CSV file")
public class ProductImportController {

    private final ProductImportService imports;
    private final JobService jobs;

    /**
     * @param imports upload handling
     * @param jobs    job operations
     */
    public ProductImportController(ProductImportService imports, JobService jobs) {
        this.imports = imports;
        this.jobs = jobs;
    }

    /**
     * @param file      the CSV
     * @param dryRun    validate only
     * @param partnerId calling partner
     * @return 202 with the job status monitor
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Scopes.HAS_PRODUCTS_WRITE)
    @Operation(operationId = "uploadProductImport", summary = "Upload a product CSV",
            description = """
                    UTF-8 CSV, max 5 MB / 10,000 rows. Columns (any order, case-insensitive): \
                    `sku,name,category,price_amount,price_currency,stock_quantity` plus optional `description,status`. \
                    File-level problems (size, type, encoding, header, row count) are rejected immediately; rows are \
                    processed asynchronously and independently: valid rows are created, invalid ones listed by line \
                    number in the job's `result`. Use `dryRun=true` to validate without creating anything.""")
    @ApiResponse(responseCode = "202", description = "Queued",
            headers = {@Header(name = HttpHeaders.LOCATION, schema = @Schema(type = "string", format = "uri")),
                    @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer"))})
    @ApiResponse(responseCode = "413", description = "File too large (`GEN-413-001`)",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(ref = "#/components/schemas/Problem")))
    @ApiResponse(responseCode = "415", ref = "#/components/responses/UnsupportedMediaType")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    @ApiResponse(responseCode = "429", description = "Too many active jobs (`JOB-429-001`)",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(ref = "#/components/schemas/Problem")))
    public ResponseEntity<JobResponse> upload(
            @Parameter(description = "CSV file (text/csv, UTF-8)") @RequestPart("file") MultipartFile file,
            @Parameter(description = "Validate only; create nothing") @RequestParam(name = "dryRun", defaultValue = "false") boolean dryRun,
            @CurrentPartner String partnerId) {
        return JobResponses.accepted(jobs.toResponse(imports.submit(partnerId, file, dryRun)));
    }

    /**
     * @param id        import id
     * @param partnerId calling partner
     * @return status, and the {@link ImportResult} once finished
     */
    @GetMapping("/{id}")
    @PreAuthorize(Scopes.HAS_PRODUCTS_READ)
    @Operation(operationId = "getProductImport", summary = "Get import status and result")
    @ApiResponse(responseCode = "200", description = "Status; `result` holds an ImportResult when SUCCEEDED")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public ResponseEntity<JobResponse> get(@PathVariable UUID id, @CurrentPartner String partnerId) {
        return JobResponses.status(jobs.toResponse(jobs.get(partnerId, JobType.PRODUCT_IMPORT, id)));
    }

    /**
     * @param id        import id
     * @param partnerId calling partner
     * @return 204
     */
    @DeleteMapping("/{id}")
    @PreAuthorize(Scopes.HAS_PRODUCTS_WRITE)
    @Operation(operationId = "deleteProductImport", summary = "Cancel or delete an import",
            description = "Cancelling stops processing at the next checkpoint; rows already created stay.")
    @ApiResponse(responseCode = "204", description = "Cancelled or deleted")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public ResponseEntity<Void> delete(@PathVariable UUID id, @CurrentPartner String partnerId) {
        jobs.cancelOrDelete(partnerId, JobType.PRODUCT_IMPORT, id);
        return ResponseEntity.noContent().build();
    }
}
