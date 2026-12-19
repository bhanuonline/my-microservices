package com.example.partnerapi.api.dto.job;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * {@code result} of a finished product import.
 *
 * @param dryRun          rows were only validated, nothing was created
 * @param total           data rows in the file
 * @param created         products created
 * @param valid           rows that passed validation (equals {@code created} unless dry run)
 * @param failed          rows rejected
 * @param errors          first 100 row errors
 * @param errorsTruncated more errors exist than listed
 */
@Schema(description = "Outcome of a product import (the job's `result`)")
public record ImportResult(boolean dryRun, int total, int created, int valid, int failed,
                           List<RowError> errors, boolean errorsTruncated) {

    /**
     * @param line      line number in the file (header = 1)
     * @param field     offending column / member, if specific
     * @param errorCode catalogue code
     * @param message   explanation
     */
    @Schema(name = "ImportRowError")
    public record RowError(@Schema(example = "7") int line, @Schema(example = "price.amount") String field,
                           @Schema(example = "GEN-422-001") String errorCode, String message) {
    }
}
