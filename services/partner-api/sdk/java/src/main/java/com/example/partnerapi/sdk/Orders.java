package com.example.partnerapi.sdk;

import com.example.partnerapi.sdk.v1.api.OrdersApi;
import com.example.partnerapi.sdk.v1.client.ApiResponse;
import com.example.partnerapi.sdk.v1.model.CreateOrderRequest;
import com.example.partnerapi.sdk.v1.model.CursorPageOrderResponse;
import com.example.partnerapi.sdk.v1.model.OrderResponse;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/** Orders (API v1, current). */
public final class Orders {

    private final OrdersApi api;

    Orders(OrdersApi api) {
        this.api = api;
    }

    /**
     * Places an order exactly once. A fresh {@code Idempotency-Key} is generated and reused by
     * every retry of this call, so a timeout followed by a retry never places it twice.
     *
     * @param request the order
     * @return the order and its ETag
     */
    public Versioned<OrderResponse> place(CreateOrderRequest request) {
        return place(UUID.randomUUID().toString(), request);
    }

    /**
     * Places an order with your own key: store it with your record before calling, and reuse it
     * if your process restarts mid-call, to get the original result instead of a second order.
     *
     * @param idempotencyKey unique per logical order
     * @param request        the order
     * @return the order and its ETag
     */
    public Versioned<OrderResponse> place(String idempotencyKey, CreateOrderRequest request) {
        ApiResponse<OrderResponse> r = Calls.call(() -> api.placeOrderWithHttpInfo(idempotencyKey, request));
        return new Versioned<>(r.getData(), Calls.etag(r.getHeaders()));
    }

    /**
     * @param id order id
     * @return the order and its ETag
     */
    public Versioned<OrderResponse> get(UUID id) {
        ApiResponse<OrderResponse> r = Calls.call(() -> api.getOrderWithHttpInfo(id));
        return new Versioned<>(r.getData(), Calls.etag(r.getHeaders()));
    }

    /**
     * @param status      statuses, or null for all
     * @param createdFrom inclusive lower bound, or null
     * @param createdTo   exclusive upper bound, or null
     * @return every matching order, newest first (lazy)
     */
    public Stream<OrderResponse> list(List<String> status, OffsetDateTime createdFrom, OffsetDateTime createdTo) {
        return Cursors.stream(
                cursor -> Calls.call(() -> api.listOrders(100, cursor, status, createdFrom, createdTo)),
                CursorPageOrderResponse::getData,
                page -> page.getPage() == null ? null : page.getPage().getNextCursor());
    }
}
