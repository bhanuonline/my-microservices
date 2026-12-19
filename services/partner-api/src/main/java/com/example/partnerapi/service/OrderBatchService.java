package com.example.partnerapi.service;

import com.example.partnerapi.api.dto.order.BatchOrders;
import com.example.partnerapi.api.dto.order.CreateOrderRequest;
import com.example.partnerapi.api.dto.order.OrderResponse;
import com.example.partnerapi.error.ApiException;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.FieldViolation;
import com.example.partnerapi.error.ProblemDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Bulk order placement with per-item outcomes ({@code 207 Multi-Status}).
 *
 * <p>Design:
 * <ul>
 *   <li><b>Independent items</b>: each order is validated and placed in its <i>own</i>
 *       transaction. One failure doesn't roll back the others (that would be all-or-nothing,
 *       a different contract).</li>
 *   <li><b>Per-item idempotency</b>: item {@code i} runs under key {@code <batch-key>#i}. If the
 *       batch request times out halfway and the partner retries it, committed items are
 *       <i>replayed</i> (same order ids, no duplicates) and only the rest execute. A single
 *       batch-level key could not give that guarantee once some items had committed.</li>
 *   <li><b>Per-item errors</b> are full RFC 9457 problems, identical to what a single
 *       {@code POST /v1/orders} would have returned, with {@code instance} pointing at the item
 *       ({@code /v1/orders/batch#/orders/2}).</li>
 * </ul>
 */
@Service
public class OrderBatchService {

    private static final Logger log = LoggerFactory.getLogger(OrderBatchService.class);
    /** Operation name used in item fingerprints. */
    static final String OPERATION = "POST /v1/orders/batch";

    private final OrderService orders;
    private final IdempotencyService idempotency;
    private final Validator validator;
    private final ProblemDetails problems;

    /**
     * @param orders      single-order use case
     * @param idempotency key store
     * @param validator   per-item Bean Validation
     * @param problems    problem builder
     */
    public OrderBatchService(OrderService orders, IdempotencyService idempotency, Validator validator, ProblemDetails problems) {
        this.orders = orders;
        this.idempotency = idempotency;
        this.validator = validator;
        this.problems = problems;
    }

    /**
     * @param partnerId calling partner
     * @param batchKey  batch Idempotency-Key
     * @param request   batch envelope (size already validated)
     * @param http      current request, for problem {@code instance}s
     * @return per-item results
     */
    public BatchOrders.Response placeAll(String partnerId, String batchKey, BatchOrders.Request request,
                                         HttpServletRequest http) {
        List<BatchOrders.Result> results = new ArrayList<>();
        List<CreateOrderRequest> items = request.orders();
        for (int i = 0; i < items.size(); i++) {
            results.add(placeOne(partnerId, batchKey, i, items.get(i), http));
        }
        int ok = (int) results.stream().filter(r -> r.status() < 300).count();
        return new BatchOrders.Response(new BatchOrders.Summary(results.size(), ok, results.size() - ok), results);
    }

    private BatchOrders.Result placeOne(String partnerId, String batchKey, int index, CreateOrderRequest item,
                                        HttpServletRequest http) {
        Set<ConstraintViolation<CreateOrderRequest>> violations = validator.validate(item);
        if (!violations.isEmpty()) {
            List<FieldViolation> errors = violations.stream()
                    .map(v -> new FieldViolation(v.getPropertyPath().toString(), v.getMessage()))
                    .sorted(Comparator.comparing(FieldViolation::field)).toList();
            return failure(index, ErrorCode.VALIDATION_FAILED,
                    "%d field(s) failed validation".formatted(errors.size()), errors, http);
        }
        try {
            ResponseEntity<OrderResponse> r = idempotency.execute(partnerId, batchKey + "#" + index, OPERATION, item,
                    OrderResponse.class, () -> {
                        Versioned<OrderResponse> placed = orders.place(partnerId, item);
                        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                                .path("/v1/orders/{id}").buildAndExpand(placed.body().id()).toUri();
                        return ResponseEntity.created(location).eTag(placed.etag()).body(placed.body());
                    });
            boolean replayed = r.getHeaders().containsKey(IdempotencyService.REPLAYED_HEADER);
            return new BatchOrders.Result(index, r.getStatusCode().value(), replayed,
                    r.getHeaders().getFirst(HttpHeaders.LOCATION), r.getBody(), null);
        } catch (ApiException e) {
            return failure(index, e.getErrorCode(), e.getMessage(), e.getViolations(), http);
        } catch (ConcurrencyFailureException e) {
            return failure(index, ErrorCode.CONCURRENT_MODIFICATION,
                    "Busy; retry the batch with the same Idempotency-Key", List.of(), http);
        } catch (RuntimeException e) {
            log.error("Batch item {} failed unexpectedly", index, e);
            return failure(index, ErrorCode.INTERNAL_ERROR,
                    "An unexpected error occurred; retry the batch with the same Idempotency-Key", List.of(), http);
        }
    }

    private BatchOrders.Result failure(int index, ErrorCode code, String detail, List<FieldViolation> errors,
                                       HttpServletRequest http) {
        ProblemDetail p = problems.create(code, HttpStatusCode.valueOf(code.status().value()), detail, errors, http);
        p.setInstance(URI.create(http.getRequestURI() + "#/orders/" + index));
        return new BatchOrders.Result(index, code.status().value(), null, null, null, p);
    }
}
