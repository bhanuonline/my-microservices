package com.example.partnerapi.api.dto.order;

import com.example.partnerapi.domain.OrderStatus;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Query parameters of {@code GET /v1/orders} (cursor pagination, newest first).
 *
 * @param limit       page size, 1–100 (default 20)
 * @param cursor      opaque token from {@code page.nextCursor}; omit for the first page
 * @param status      status filter, comma-separated
 * @param createdFrom inclusive lower bound on creation time (ISO-8601)
 * @param createdTo   exclusive upper bound on creation time (ISO-8601)
 */
public record OrderSearchParams(
        @Parameter(description = "Page size (1-100)", example = "20")
        @Min(1) @Max(100) Integer limit,

        @Parameter(description = "Opaque cursor from page.nextCursor. Must be used with the same filters it was issued for.")
        @Size(max = 500) String cursor,

        @Parameter(description = "Status filter, comma-separated", example = "PLACED,SHIPPED")
        @Size(max = 4) List<OrderStatus> status,

        @Parameter(description = "Created at or after (ISO-8601 UTC)", schema = @Schema(type = "string", format = "date-time"))
        Instant createdFrom,

        @Parameter(description = "Created before (ISO-8601 UTC)", schema = @Schema(type = "string", format = "date-time"))
        Instant createdTo) {

    /** Applies defaults. */
    public OrderSearchParams {
        limit = limit == null ? 20 : limit;
    }

    /** @return {@code false} when the time range is empty or inverted */
    @AssertTrue(message = "createdFrom must be before createdTo")
    @Schema(hidden = true)
    public boolean isCreatedRangeOrdered() {
        return createdFrom == null || createdTo == null || createdFrom.isBefore(createdTo);
    }

    /**
     * @return stable fingerprint of the filters (not limit or cursor), bound into cursors so a
     *         cursor cannot be reused with a different result set
     */
    public String filterFingerprint() {
        String statuses = status == null ? "*" : status.stream().map(Enum::name).sorted().distinct()
                .collect(Collectors.joining(","));
        return Integer.toHexString((statuses + "|" + createdFrom + "|" + createdTo).hashCode());
    }
}
