package com.example.partnerapi.job;

import com.example.partnerapi.api.dto.CreateProductRequest;
import com.example.partnerapi.api.dto.job.ImportResult;
import com.example.partnerapi.csv.CsvReader;
import com.example.partnerapi.error.ApiException;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.FieldViolation;
import com.example.partnerapi.service.ProductService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Processes an uploaded product CSV row by row.
 *
 * <p><b>Partial success by design</b>: each row is created in its own transaction (through
 * the same {@link ProductService#create} as the REST endpoint), so 9,990 good rows are not
 * thrown away because of 10 bad ones. The result lists the bad rows by line number; the
 * partner fixes and re-uploads only those. {@code dryRun} validates every row without
 * creating anything.
 *
 * <p>Re-running after a crash is safe: rows created by the first run fail the second time
 * with {@code PRD-409-001} (duplicate SKU) instead of being duplicated.
 */
@Component
public class ProductImportHandler implements JobHandler {

    private static final int MAX_REPORTED_ERRORS = 100;
    private static final int PROGRESS_EVERY = 50;

    private final JobFileStore store;
    private final ProductService products;
    private final Validator validator;
    private final ObjectMapper objectMapper;

    /**
     * @param store        upload storage
     * @param products     product creation (same rules as the API)
     * @param validator    Bean Validation
     * @param objectMapper result serialisation
     */
    public ProductImportHandler(JobFileStore store, ProductService products, Validator validator, ObjectMapper objectMapper) {
        this.store = store;
        this.products = products;
        this.validator = validator;
        this.objectMapper = objectMapper;
    }

    @Override
    public JobType type() {
        return JobType.PRODUCT_IMPORT;
    }

    @Override
    public Outcome run(JobContext ctx) throws Exception {
        Job job = ctx.job();
        ProductImportService.Params params = ctx.params(ProductImportService.Params.class);
        String text;
        try (InputStream in = store.open(JobFileStore.inputName(job.getPublicId()))) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        List<CsvReader.Row> rows = CsvReader.parse(text);           // validated at upload
        ProductCsv layout = ProductCsv.fromHeader(rows.get(0).cells(), new ArrayList<>());
        int total = rows.size() - 1;
        ctx.progress(0, total);

        List<ImportResult.RowError> errors = new ArrayList<>();
        int failedRows = 0;
        int errorCount = 0;
        int created = 0;
        int valid = 0;
        Set<String> seenSkus = new HashSet<>();
        for (int r = 1; r <= total; r++) {
            CsvReader.Row row = rows.get(r);
            List<ImportResult.RowError> rowErrors = processRow(job.getOwnerId(), layout, row, params.dryRun(), seenSkus);
            if (rowErrors.isEmpty()) {
                valid++;
                if (!params.dryRun()) {
                    created++;
                }
            } else {
                failedRows++;
                errorCount += rowErrors.size();
                for (ImportResult.RowError e : rowErrors) {
                    if (errors.size() < MAX_REPORTED_ERRORS) {
                        errors.add(e);
                    }
                }
            }
            if (r % PROGRESS_EVERY == 0) {
                ctx.progress(r, total);
            }
        }
        ImportResult result = new ImportResult(params.dryRun(), total, created, valid, failedRows, errors,
                errorCount > errors.size());
        return new Outcome(objectMapper.writeValueAsString(result), null, total);
    }

    private List<ImportResult.RowError> processRow(String owner, ProductCsv layout, CsvReader.Row row, boolean dryRun,
                                                   Set<String> seenSkus) {
        int line = row.line();
        if (row.cells().size() < layout.width()) {
            return List.of(new ImportResult.RowError(line, null, ErrorCode.VALIDATION_FAILED.code(),
                    "has %d cells; the header has %d".formatted(row.cells().size(), layout.width())));
        }
        List<FieldViolation> conversion = new ArrayList<>();
        CreateProductRequest request = layout.toRequest(row.cells(), conversion);
        if (request == null) {
            return toErrors(line, ErrorCode.VALIDATION_FAILED, conversion);
        }
        Set<ConstraintViolation<CreateProductRequest>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            return toErrors(line, ErrorCode.VALIDATION_FAILED, violations.stream()
                    .map(v -> new FieldViolation(v.getPropertyPath().toString(), v.getMessage())).toList());
        }
        if (!seenSkus.add(request.sku())) {
            return List.of(new ImportResult.RowError(line, "sku", ErrorCode.DUPLICATE_SKU.code(),
                    "appears on an earlier line of this file"));
        }
        if (dryRun) {
            return List.of();
        }
        try {
            products.create(owner, request);
            return List.of();
        } catch (ApiException e) {
            if (e.getViolations().isEmpty()) {
                return List.of(new ImportResult.RowError(line, null, e.getErrorCode().code(), e.getMessage()));
            }
            return toErrors(line, e.getErrorCode(), e.getViolations());
        }
    }

    private static List<ImportResult.RowError> toErrors(int line, ErrorCode code, List<FieldViolation> violations) {
        return violations.stream().sorted(Comparator.comparing(FieldViolation::field))
                .map(v -> new ImportResult.RowError(line, v.field(), code.code(), v.message())).toList();
    }
}
