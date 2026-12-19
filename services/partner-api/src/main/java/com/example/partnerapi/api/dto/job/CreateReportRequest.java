package com.example.partnerapi.api.dto.job;

import com.example.partnerapi.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * Body of {@code POST /v1/reports}: an order-lines CSV for a time window (at most 366 days).
 *
 * @param createdFrom inclusive lower bound on order creation
 * @param createdTo   exclusive upper bound
 * @param status      statuses to include; omitted = all
 */
@Schema(description = "Order report to generate")
public record CreateReportRequest(
        @Schema(example = "2026-01-01T00:00:00Z") @NotNull Instant createdFrom,
        @Schema(example = "2026-12-31T00:00:00Z") @NotNull Instant createdTo,
        @Schema(example = "[\"DELIVERED\"]") @Size(max = 4) List<@NotNull OrderStatus> status) {
}
