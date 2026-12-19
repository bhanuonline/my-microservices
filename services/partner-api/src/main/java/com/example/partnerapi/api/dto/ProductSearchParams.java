package com.example.partnerapi.api.dto;

import com.example.partnerapi.domain.ProductStatus;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Query parameters of {@code GET /v1/products}, bound and validated as one object.
 *
 * <p>Invalid values produce {@code 400 INVALID_PARAMETER} with one entry per bad parameter.
 * Type errors (e.g. {@code size=abc}, an unknown {@code status}) are reported first: when a value
 * cannot even be converted, the record is not constructed and constraint checks do not run.
 *
 * @param page     zero-based page index
 * @param size     page size, 1..100
 * @param sort     comma-separated fields, {@code -} prefix for descending
 * @param status   filter by one or more statuses ({@code status=ACTIVE,DRAFT})
 * @param category exact category match, case-insensitive
 * @param q        case-insensitive substring of the name
 * @param minPrice inclusive lower price bound (requires {@code currency})
 * @param maxPrice inclusive upper price bound (requires {@code currency})
 * @param currency ISO 4217 code to filter by
 * @param fields   sparse fieldset, comma-separated top-level members
 */
public record ProductSearchParams(
        @Parameter(description = "Zero-based page index", example = "0")
        @Min(0) @Max(10_000) Integer page,

        @Parameter(description = "Page size (1-100)", example = "20")
        @Min(1) @Max(100) Integer size,

        @Parameter(description = "Sort fields: name, price, stockQuantity, createdAt, updatedAt, sku. "
                + "Prefix with '-' for descending. Default: -createdAt", example = "-price,name")
        @Pattern(regexp = "-?[a-zA-Z]+(,-?[a-zA-Z]+){0,4}", message = "must look like 'field' or '-field', comma-separated, max 5")
        String sort,

        @Parameter(description = "Status filter, comma-separated", example = "ACTIVE,OUT_OF_STOCK")
        @Size(max = 4) List<ProductStatus> status,

        @Parameter(description = "Category, exact match", example = "ELECTRONICS")
        @Size(max = 60) String category,

        @Parameter(description = "Name contains (case-insensitive)", example = "laptop")
        @Size(min = 2, max = 100) String q,

        @Parameter(description = "Minimum price (inclusive)", schema = @Schema(type = "string", example = "1000"))
        @DecimalMin("0") BigDecimal minPrice,

        @Parameter(description = "Maximum price (inclusive)", schema = @Schema(type = "string", example = "100000"))
        @DecimalMin("0") BigDecimal maxPrice,

        @Parameter(description = "Currency filter (ISO 4217)", example = "INR")
        @Pattern(regexp = "[A-Z]{3}", message = "must be a 3-letter upper-case ISO 4217 code") String currency,

        @Parameter(description = "Sparse fieldset: only return these members (id is always included)", example = "id,name,price")
        @Size(max = 300) String fields) {

    /** Applies paging defaults. */
    public ProductSearchParams {
        page = page == null ? 0 : page;
        size = size == null ? 20 : size;
    }

    /** @return {@code false} when the price range is inverted */
    @AssertTrue(message = "minPrice must not be greater than maxPrice")
    @Schema(hidden = true)
    public boolean isPriceRangeOrdered() {
        return minPrice == null || maxPrice == null || minPrice.compareTo(maxPrice) <= 0;
    }

    /** @return {@code false} when a price bound is given without a currency (amounts are not comparable across currencies) */
    @AssertTrue(message = "currency is required when filtering by price")
    @Schema(hidden = true)
    public boolean isCurrencyPresentForPriceFilter() {
        return (minPrice == null && maxPrice == null) || currency != null;
    }
}
