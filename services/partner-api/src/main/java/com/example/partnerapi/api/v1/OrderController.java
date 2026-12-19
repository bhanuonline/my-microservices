package com.example.partnerapi.api.v1;

import com.example.partnerapi.api.dto.CursorPage;
import com.example.partnerapi.api.dto.order.BatchOrders;
import com.example.partnerapi.api.dto.order.CreateOrderRequest;
import com.example.partnerapi.api.dto.order.OrderActions;
import com.example.partnerapi.api.dto.order.OrderResponse;
import com.example.partnerapi.api.dto.order.OrderSearchParams;
import com.example.partnerapi.csv.CsvWriter;
import com.example.partnerapi.domain.Order;
import com.example.partnerapi.domain.OrderStatus;
import com.example.partnerapi.security.CurrentPartner;
import com.example.partnerapi.security.Scopes;
import com.example.partnerapi.service.IdempotencyService;
import com.example.partnerapi.service.OrderAssembler;
import com.example.partnerapi.service.OrderBatchService;
import com.example.partnerapi.service.OrderExportService;
import com.example.partnerapi.service.OrderService;
import com.example.partnerapi.service.Versioned;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import java.net.URI;
import java.util.UUID;

/**
 * {@code /v1/orders} – order placement and lifecycle.
 *
 * <table>
 *   <caption>Endpoints</caption>
 *   <tr><th>Method</th><th>Path</th><th>Success</th><th>Notes</th></tr>
 *   <tr><td>POST</td><td>/v1/orders</td><td>201</td><td>{@code Idempotency-Key} required</td></tr>
 *   <tr><td>POST</td><td>/v1/orders/batch</td><td>207</td><td>up to 50, per-item results, {@code Idempotency-Key} required</td></tr>
 *   <tr><td>GET</td><td>/v1/orders</td><td>200</td><td>cursor pagination, newest first</td></tr>
 *   <tr><td>GET</td><td>/v1/orders/export</td><td>200</td><td>streamed CSV / NDJSON, ≤ 31 days</td></tr>
 *   <tr><td>GET</td><td>/v1/orders/{id}</td><td>200 / 304</td><td>ETag</td></tr>
 *   <tr><td>POST</td><td>/v1/orders/{id}/cancel | ship | deliver</td><td>200</td><td>state machine; 409 when not allowed; optional If-Match</td></tr>
 * </table>
 * Orders cannot be edited or deleted ({@code PUT/PATCH/DELETE} give 405): they change only
 * through actions, so every change has an explicit meaning and audit entry.
 */
@RestController
@RequestMapping(path = "/v1/orders", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Orders", description = "Place orders and drive their lifecycle")
public class OrderController {

    private static final String CSV = "text/csv";
    private static final String NDJSON = "application/x-ndjson";

    private static final String IDEMPOTENCY_DOC = """
            Unique key per logical operation (a UUID is recommended). Retrying with the same key and \
            the same body returns the original response with `Idempotent-Replayed: true` instead of \
            creating a duplicate. Same key + different body → 422; same key while the first request \
            is still running → 409 with Retry-After. Keys are kept for 24h.""";
    private static final String IF_MATCH_DOC = "Optional ETag; when sent, the action fails with 412 if the order changed since.";

    private final OrderService service;
    private final OrderBatchService batch;
    private final IdempotencyService idempotency;
    private final OrderExportService export;
    private final OrderAssembler assembler;
    private final ObjectMapper objectMapper;

    /**
     * @param service     order use cases
     * @param batch       bulk placement
     * @param idempotency  Idempotency-Key handling
     * @param export       chunked order reader for streaming exports
     * @param assembler    order representation (NDJSON export)
     * @param objectMapper JSON serialisation (NDJSON export)
     */
    public OrderController(OrderService service, OrderBatchService batch, IdempotencyService idempotency,
                           OrderExportService export, OrderAssembler assembler, ObjectMapper objectMapper) {
        this.service = service;
        this.batch = batch;
        this.idempotency = idempotency;
        this.export = export;
        this.assembler = assembler;
        this.objectMapper = objectMapper;
    }

    /**
     * Streams all orders of a window (max 31 days) as CSV or NDJSON.
     *
     * <p>Synchronous streaming suits <i>moderate</i> exports: the first bytes leave at once,
     * memory stays constant (keyset chunks, chunked transfer encoding), no job to poll. The
     * trade-off: once the 200 and the first bytes are sent, a failure can no longer be reported
     * as a problem; the server can only abort the connection, so the client sees a truncated
     * transfer. Hence the window limit: larger exports go through {@code POST /v1/reports}.
     *
     * @param createdFrom inclusive lower bound
     * @param createdTo   exclusive upper bound
     * @param status      optional status filter
     * @param accept      {@code text/csv} (default) or {@code application/x-ndjson}
     * @param partnerId   calling partner
     * @return streaming body
     */
    @GetMapping(path = "/export", produces = {CSV, NDJSON})
    @PreAuthorize(Scopes.HAS_ORDERS_READ)
    @Operation(operationId = "exportOrders", summary = "Stream orders (CSV or NDJSON)",
            description = """
                    Streams every matching order, newest first. `Accept: text/csv` (one row per order line) or                     `Accept: application/x-ndjson` (one order JSON per line). The window may span at most 31 days;                     for larger exports use `POST /v1/reports`. A failure after streaming started truncates the                     response instead of producing an error body: validate CSV row counts / NDJSON line parse.""")
    @ApiResponse(responseCode = "200", description = "Streamed",
            content = {@Content(mediaType = CSV, schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = NDJSON, schema = @Schema(type = "string"))})
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    public ResponseEntity<StreamingResponseBody> export(
            @RequestParam Instant createdFrom,
            @RequestParam Instant createdTo,
            @RequestParam(required = false) List<OrderStatus> status,
            @Parameter(hidden = true) @RequestHeader(name = HttpHeaders.ACCEPT, required = false) String accept,
            @CurrentPartner String partnerId) {
        OrderExportService.Filter filter = new OrderExportService.Filter(createdFrom, createdTo, status);
        filter.requireWindow(Duration.ofDays(31));          // validated before the 200 is committed
        boolean ndjson = prefersNdjson(accept);
        StreamingResponseBody body = out -> {
            Writer w = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
            CsvWriter csv = new CsvWriter(w);
            if (!ndjson) {
                csv.row(OrderExportService.CSV_HEADER);
            }
            export.forEachChunk(partnerId, filter, chunk -> {
                for (Order o : chunk) {
                    if (ndjson) {
                        w.write(objectMapper.writeValueAsString(assembler.toResponse(o)));
                        w.write('\n');
                    } else {
                        for (List<Object> row : OrderExportService.csvRows(o)) {
                            csv.row(row);
                        }
                    }
                }
                w.flush();                                   // push each chunk to the client
            });
            w.flush();
        };
        String filename = "orders-export." + (ndjson ? "ndjson" : "csv");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType((ndjson ? NDJSON : CSV) + ";charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    /** Server-driven negotiation between the two producible types; CSV when equal or wildcard. */
    private static boolean prefersNdjson(String accept) {
        if (accept == null || accept.isBlank()) {
            return false;
        }
        MediaType nd = MediaType.parseMediaType(NDJSON);
        MediaType csv = MediaType.parseMediaType(CSV);
        double ndQ = 0;
        double csvQ = 0;
        for (MediaType m : MediaType.parseMediaTypes(accept)) {
            if (!m.isWildcardType() && !m.isWildcardSubtype()) {
                if (m.isCompatibleWith(nd)) {
                    ndQ = Math.max(ndQ, m.getQualityValue());
                }
                if (m.isCompatibleWith(csv)) {
                    csvQ = Math.max(csvQ, m.getQualityValue());
                }
            }
        }
        return ndQ > csvQ;
    }

    /**
     * Places an order exactly once per Idempotency-Key.
     *
     * @param key       Idempotency-Key header
     * @param body      validated order
     * @param partnerId calling partner
     * @return 201 with Location and ETag (fresh or replayed)
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Scopes.HAS_ORDERS_WRITE)
    @Operation(operationId = "placeOrder", summary = "Place an order",
            description = "Reserves stock and snapshots current prices. Prices are always taken from the catalogue, never from the request.")
    @ApiResponse(responseCode = "201", description = "Placed (or replayed)",
            headers = {
                    @Header(name = HttpHeaders.LOCATION, schema = @Schema(type = "string", format = "uri")),
                    @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"),
                    @Header(name = IdempotencyService.REPLAYED_HEADER, description = "`true` when this is a stored response replayed for a retried key",
                            schema = @Schema(type = "string"))})
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/UnsupportedMediaType")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    public ResponseEntity<OrderResponse> place(
            @Parameter(description = IDEMPOTENCY_DOC, required = true, example = "3f2a8c1e-9b7d-4e2a-a1c5-7d9e0b4f6a21")
            @RequestHeader(name = IdempotencyService.HEADER, required = false) String key,
            @Valid @RequestBody CreateOrderRequest body,
            @CurrentPartner String partnerId) {
        return idempotency.execute(partnerId, key, "POST /v1/orders", body, OrderResponse.class, () -> {
            Versioned<OrderResponse> placed = service.place(partnerId, body);
            URI location = ServletUriComponentsBuilder.fromCurrentRequestUri()
                    .path("/{id}").buildAndExpand(placed.body().id()).toUri();
            return ResponseEntity.created(location).eTag(placed.etag()).body(placed.body());
        });
    }

    /**
     * Places up to 50 orders, each independently.
     *
     * @param key       batch Idempotency-Key
     * @param body      envelope
     * @param partnerId calling partner
     * @param request   current request
     * @return 207 with one result per item
     */
    @PostMapping(path = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Scopes.HAS_ORDERS_WRITE)
    @Operation(operationId = "placeOrdersBatch", summary = "Place orders in bulk",
            description = """
                    Places up to 50 orders. Items are independent: each succeeds or fails on its own, and the \
                    response is always **207 Multi-Status** with one result per input index (`status` 201 + order, \
                    or an error problem). Retrying the batch with the same `Idempotency-Key` replays items that \
                    already succeeded (`replayed: true`) and retries only the failed ones.""")
    @ApiResponse(responseCode = "207", description = "Per-item results")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/UnsupportedMediaType")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    public ResponseEntity<BatchOrders.Response> placeBatch(
            @Parameter(description = IDEMPOTENCY_DOC, required = true)
            @RequestHeader(name = IdempotencyService.HEADER, required = false) String key,
            @Valid @RequestBody BatchOrders.Request body,
            @CurrentPartner String partnerId,
            HttpServletRequest request) {
        IdempotencyService.validateKey(key);   // fail fast, before any item runs
        return ResponseEntity.status(HttpStatus.MULTI_STATUS).body(batch.placeAll(partnerId, key, body, request));
    }

    /**
     * Lists orders, newest first, with cursor pagination.
     *
     * @param params    filters, limit, cursor
     * @param partnerId calling partner
     * @return one page
     */
    @GetMapping
    @PreAuthorize(Scopes.HAS_ORDERS_READ)
    @Operation(operationId = "listOrders", summary = "List orders",
            description = """
                    Newest first. **Cursor pagination**: follow `links.next` (or pass `page.nextCursor` as `cursor`) \
                    until `page.hasMore` is false. Cursors are opaque, signed, and only valid with the filters \
                    they were issued for. Results stay consistent while new orders are being placed.""")
    @ApiResponse(responseCode = "200", description = "A page of orders")
    public ResponseEntity<CursorPage<OrderResponse>> list(@Valid @ParameterObject OrderSearchParams params,
                                                          @CurrentPartner String partnerId) {
        OrderService.Slice slice = service.list(partnerId, params);
        String self = ServletUriComponentsBuilder.fromCurrentRequest().build().toUriString();
        String next = slice.nextCursor() == null ? null
                : ServletUriComponentsBuilder.fromCurrentRequest().replaceQueryParam("cursor", slice.nextCursor())
                .build().toUriString();
        CursorPage<OrderResponse> body = new CursorPage<>(slice.data(),
                new CursorPage.Meta(params.limit(), slice.hasMore(), slice.nextCursor()),
                new CursorPage.Links(self, next));
        ResponseEntity.BodyBuilder ok = ResponseEntity.ok().cacheControl(CacheControl.noCache());
        if (next != null) {
            ok.header(HttpHeaders.LINK, "<" + next + ">; rel=\"next\"");
        }
        return ok.body(body);
    }

    /**
     * @param id        order id
     * @param partnerId calling partner
     * @return the order with its ETag
     */
    @GetMapping("/{id}")
    @PreAuthorize(Scopes.HAS_ORDERS_READ)
    @Operation(operationId = "getOrder", summary = "Get an order")
    @ApiResponse(responseCode = "200", description = "The order",
            headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "304", description = "Not modified")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public ResponseEntity<OrderResponse> get(@PathVariable UUID id, @CurrentPartner String partnerId) {
        Versioned<OrderResponse> o = service.get(partnerId, id);
        return ResponseEntity.ok().eTag(o.etag()).cacheControl(CacheControl.noCache().cachePrivate()).body(o.body());
    }

    /**
     * @param id        order id
     * @param ifMatch   optional ETag
     * @param body      reason
     * @param partnerId calling partner
     * @return updated order
     */
    @PostMapping(path = "/{id}/cancel", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Scopes.HAS_ORDERS_WRITE)
    @Operation(operationId = "cancelOrder", summary = "Cancel an order", description = "Allowed while `PLACED`. Returns reserved stock to the products.")
    @ApiResponse(responseCode = "200", description = "Cancelled", headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    @ApiResponse(responseCode = "412", ref = "#/components/responses/PreconditionFailed")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    public ResponseEntity<OrderResponse> cancel(
            @PathVariable UUID id,
            @Parameter(description = IF_MATCH_DOC) @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody OrderActions.Cancel body,
            @CurrentPartner String partnerId) {
        return versioned(service.cancel(partnerId, id, ifMatch, body.reason()));
    }

    /**
     * @param id        order id
     * @param ifMatch   optional ETag
     * @param body      carrier data
     * @param partnerId calling partner
     * @return updated order
     */
    @PostMapping(path = "/{id}/ship", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Scopes.HAS_ORDERS_WRITE)
    @Operation(operationId = "shipOrder", summary = "Mark an order shipped", description = "Allowed while `PLACED`.")
    @ApiResponse(responseCode = "200", description = "Shipped", headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    @ApiResponse(responseCode = "412", ref = "#/components/responses/PreconditionFailed")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    public ResponseEntity<OrderResponse> ship(
            @PathVariable UUID id,
            @Parameter(description = IF_MATCH_DOC) @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody OrderActions.Ship body,
            @CurrentPartner String partnerId) {
        return versioned(service.ship(partnerId, id, ifMatch, body.carrier(), body.trackingNumber()));
    }

    /**
     * @param id        order id
     * @param ifMatch   optional ETag
     * @param partnerId calling partner
     * @return updated order
     */
    @PostMapping("/{id}/deliver")
    @PreAuthorize(Scopes.HAS_ORDERS_WRITE)
    @Operation(operationId = "deliverOrder", summary = "Mark an order delivered", description = "Allowed while `SHIPPED`. No request body.")
    @ApiResponse(responseCode = "200", description = "Delivered", headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    @ApiResponse(responseCode = "412", ref = "#/components/responses/PreconditionFailed")
    public ResponseEntity<OrderResponse> deliver(
            @PathVariable UUID id,
            @Parameter(description = IF_MATCH_DOC) @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @CurrentPartner String partnerId) {
        return versioned(service.deliver(partnerId, id, ifMatch));
    }

    private static ResponseEntity<OrderResponse> versioned(Versioned<OrderResponse> v) {
        return ResponseEntity.ok().eTag(v.etag()).body(v.body());
    }
}
