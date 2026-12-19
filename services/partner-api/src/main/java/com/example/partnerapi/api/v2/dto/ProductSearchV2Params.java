package com.example.partnerapi.api.v2.dto;

import com.example.partnerapi.domain.ProductStatus;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Query parameters of {@code GET /v2/products}: filters plus cursor paging. No {@code page},
 * no {@code sort}, no totals: order is fixed (newest first), which is what makes keyset paging
 * possible.
 *
 * @param limit    page size, 1..100 (default 20)
 * @param cursor   opaque cursor from {@code page.nextCursor}
 * @param status   status filter
 * @param category category, exact match
 * @param q        name contains
 * @param currency currency filter
 */
public record ProductSearchV2Params(
        @Parameter(description = "Page size (1-100)", example = "20")
        @Min(1) @Max(100) Integer limit,
        @Parameter(description = "Opaque cursor from page.nextCursor. Must be used with the same filters it was issued for.")
        @Size(max = 500) String cursor,
        @Parameter(description = "Status filter, comma-separated", example = "ACTIVE,OUT_OF_STOCK")
        @Size(max = 4) List<ProductStatus> status,
        @Parameter(description = "Category, exact match", example = "ELECTRONICS")
        @Size(max = 60) String category,
        @Parameter(description = "Name contains (case-insensitive)", example = "laptop")
        @Size(min = 2, max = 100) String q,
        @Parameter(description = "Currency filter (ISO 4217)", example = "INR")
        @Pattern(regexp = "[A-Z]{3}", message = "must be a 3-letter upper-case ISO 4217 code") String currency) {

    /** Applies the default page size. */
    public ProductSearchV2Params {
        limit = limit == null ? 20 : limit;
    }
}
