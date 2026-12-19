package com.example.partnerapi.api.dto.order;

import com.example.partnerapi.api.dto.ApiProblem;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ProblemDetail;

import java.util.List;

/**
 * Bulk order placement: {@code POST /v1/orders/batch}.
 *
 * <p>Items are processed <b>independently</b>: a bad item does not stop the others, and the
 * response ({@code 207 Multi-Status}) reports one result per input index. Items are
 * deliberately <i>not</i> {@code @Valid}-ated as a group. One invalid line would otherwise
 * reject the whole batch with a single 422, defeating partial success.
 */
public final class BatchOrders {

    private BatchOrders() {
    }

    /** @param orders 1–50 orders, each validated individually */
    @Schema(name = "BatchCreateOrdersRequest")
    public record Request(@NotEmpty @Size(max = 50) List<@NotNull CreateOrderRequest> orders) {
    }

    /**
     * @param summary counts
     * @param results one per input order, same order as the request
     */
    @Schema(name = "BatchCreateOrdersResponse", description = "Per-item outcome (HTTP 207 Multi-Status)")
    public record Response(Summary summary, List<Result> results) {
    }

    /**
     * @param total     items received
     * @param succeeded items with a 2xx status
     * @param failed    items with an error
     */
    @Schema(name = "BatchSummary")
    public record Summary(int total, int succeeded, int failed) {
    }

    /**
     * @param index    position in the request
     * @param status   HTTP status this item would have had as a single request (201, 422 ...)
     * @param replayed whether the result was replayed from a previous attempt of the same batch
     * @param location URL of the created order (success only)
     * @param order    created order (success only)
     * @param error    RFC 9457 problem (failure only)
     */
    @Schema(name = "BatchResult")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Result(int index, int status, Boolean replayed, String location, OrderResponse order,
                         @Schema(implementation = ApiProblem.class) ProblemDetail error) {
    }
}
