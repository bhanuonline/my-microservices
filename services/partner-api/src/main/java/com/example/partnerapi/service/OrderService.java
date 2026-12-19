package com.example.partnerapi.service;

import com.example.partnerapi.api.dto.order.CreateOrderRequest;
import com.example.partnerapi.api.dto.order.OrderResponse;
import com.example.partnerapi.api.dto.order.OrderSearchParams;
import com.example.partnerapi.domain.Order;
import com.example.partnerapi.domain.OrderItem;
import com.example.partnerapi.domain.OrderStatus;
import com.example.partnerapi.domain.Product;
import com.example.partnerapi.domain.ProductStatus;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.ConflictException;
import com.example.partnerapi.error.Exceptions.FieldRuleViolationException;
import com.example.partnerapi.error.Exceptions.ResourceNotFoundException;
import com.example.partnerapi.error.FieldViolation;
import com.example.partnerapi.repository.OrderRepository;
import com.example.partnerapi.repository.ProductRepository;
import com.example.partnerapi.web.CursorCodec;
import com.example.partnerapi.web.ETags;
import com.example.partnerapi.webhook.WebhookEventType;
import com.example.partnerapi.webhook.WebhookPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Order use cases: placement with stock reservation, the order state machine, and keyset
 * pagination. All operations are scoped to the calling partner.
 *
 * <p><b>Placement rules</b>, checked in this order (each failure lists <i>every</i> offending
 * line, e.g. {@code items[2].quantity}, so a client can fix them all at once):
 * <ol>
 *   <li>a product appears on one line only: {@code ORD-422-005};</li>
 *   <li>every product exists and is the caller's: {@code ORD-422-003};</li>
 *   <li>every product is {@code ACTIVE}: {@code ORD-422-002};</li>
 *   <li>all products share one currency: {@code ORD-422-004};</li>
 *   <li>enough stock for every line: {@code ORD-422-001}.</li>
 * </ol>
 * Products are row-locked for the duration of the transaction, so two concurrent orders for
 * the last unit cannot both succeed.
 */
@Service
@Transactional(readOnly = true)
public class OrderService {

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    private final OrderRepository orders;
    private final ProductRepository products;
    private final OrderAssembler assembler;
    private final CursorCodec cursors;
    private final WebhookPublisher webhooks;

    /**
     * @param orders    order persistence
     * @param products  product persistence (stock)
     * @param assembler response builder
     * @param cursors   cursor encoding
     * @param webhooks  event outbox (joins each use case's transaction)
     */
    public OrderService(OrderRepository orders, ProductRepository products, OrderAssembler assembler, CursorCodec cursors,
                        WebhookPublisher webhooks) {
        this.webhooks = webhooks;
        this.orders = orders;
        this.products = products;
        this.assembler = assembler;
        this.cursors = cursors;
    }

    /**
     * One slice of a cursor-paginated listing.
     *
     * @param data       orders on this page
     * @param hasMore    whether another page exists
     * @param nextCursor cursor for the next page, or {@code null}
     */
    public record Slice(List<OrderResponse> data, boolean hasMore, String nextCursor) {
    }

    /**
     * Places an order: validates lines, reserves stock, snapshots prices.
     *
     * @param partnerId calling partner
     * @param request   validated request
     * @return the new order and its version
     */
    @Transactional
    public Versioned<OrderResponse> place(String partnerId, CreateOrderRequest request) {
        List<CreateOrderRequest.Line> lines = request.items();
        rejectDuplicateLines(lines);

        List<UUID> ids = lines.stream().map(CreateOrderRequest.Line::productId).toList();
        Map<UUID, Product> locked = products.lockForOrder(partnerId, ids).stream()
                .collect(Collectors.toMap(Product::getPublicId, Function.identity()));

        check(ErrorCode.UNKNOWN_PRODUCT, "productId", lines,
                (i, l) -> locked.containsKey(l.productId()) ? null : "is not one of your products");
        check(ErrorCode.PRODUCT_NOT_ORDERABLE, "productId", lines,
                (i, l) -> locked.get(l.productId()).getStatus() == ProductStatus.ACTIVE ? null
                        : "is " + locked.get(l.productId()).getStatus() + "; only ACTIVE products can be ordered");
        String currency = locked.get(lines.get(0).productId()).getPriceCurrency();
        check(ErrorCode.MIXED_CURRENCY, "productId", lines,
                (i, l) -> locked.get(l.productId()).getPriceCurrency().equals(currency) ? null
                        : "is priced in " + locked.get(l.productId()).getPriceCurrency() + ", the order is in " + currency);
        check(ErrorCode.INSUFFICIENT_STOCK, "quantity", lines,
                (i, l) -> locked.get(l.productId()).getStockQuantity() >= l.quantity() ? null
                        : "exceeds available stock (" + locked.get(l.productId()).getStockQuantity() + ")");

        List<Map.Entry<Product, Integer>> reserved = new ArrayList<>();
        for (CreateOrderRequest.Line line : lines) {
            Product p = locked.get(line.productId());
            p.setStockQuantity(p.getStockQuantity() - line.quantity());
            if (p.getStockQuantity() == 0) {
                p.setStatus(ProductStatus.OUT_OF_STOCK);          // keeps rule PRD-422-002 true
            }
            reserved.add(Map.entry(p, line.quantity()));
        }
        Order order = orders.saveAndFlush(Order.place(partnerId, request.externalReference(),
                OrderAssembler.toDomain(request.shippingAddress()), reserved, currency));
        audit.info("partner={} action=order.place order={} lines={} total={} {}", partnerId,
                order.getPublicId(), lines.size(), order.getTotalAmount(), currency);
        OrderResponse response = assembler.toResponse(order);
        webhooks.publish(partnerId, WebhookEventType.ORDER_PLACED, response);    // same transaction: outbox
        return new Versioned<>(response, order.getVersion());
    }

    /**
     * @param partnerId calling partner
     * @param id        order id
     * @return the order and its version
     */
    public Versioned<OrderResponse> get(String partnerId, UUID id) {
        Order o = load(partnerId, id);
        return new Versioned<>(assembler.toResponse(o), o.getVersion());
    }

    /**
     * Keyset-paginated listing, newest first.
     *
     * @param partnerId calling partner
     * @param params    filters, limit and cursor
     * @return one slice
     */
    public Slice list(String partnerId, OrderSearchParams params) {
        String filters = params.filterFingerprint();
        CursorCodec.Position after = cursors.decode(params.cursor(), filters);
        List<OrderStatus> statuses = params.status() == null || params.status().isEmpty()
                ? Arrays.asList(OrderStatus.values()) : params.status();
        List<Order> rows = orders.findPage(partnerId, statuses,
                params.createdFrom() == null ? Instant.EPOCH : params.createdFrom(),
                params.createdTo() == null ? Instant.parse("9999-12-31T00:00:00Z") : params.createdTo(),
                after == null ? null : after.createdAt(),
                after == null ? null : after.id(),
                Limit.of(params.limit() + 1));                    // one extra row = "is there more?"
        boolean hasMore = rows.size() > params.limit();
        List<Order> page = hasMore ? rows.subList(0, params.limit()) : rows;
        String next = null;
        if (hasMore) {
            Order last = page.get(page.size() - 1);
            next = cursors.encode(new CursorCodec.Position(last.getCreatedAt(), last.getPublicId()), filters);
        }
        return new Slice(page.stream().map(assembler::toResponse).toList(), hasMore, next);
    }

    /**
     * Cancels a {@code PLACED} order and returns its stock.
     *
     * @param partnerId calling partner
     * @param id        order id
     * @param ifMatch   optional {@code If-Match}; checked when present
     * @param reason    cancellation reason
     * @return the updated order
     */
    @Transactional
    public Versioned<OrderResponse> cancel(String partnerId, UUID id, String ifMatch, String reason) {
        Order o = loadForAction(partnerId, id, ifMatch, "cancel", o2 -> o2.getStatus().canCancel());
        Map<UUID, Integer> qty = o.getItems().stream()
                .collect(Collectors.toMap(OrderItem::getProductId, OrderItem::getQuantity));
        // Products deleted since the order was placed are simply not restocked.
        for (Product p : products.lockForOrder(partnerId, qty.keySet())) {
            p.setStockQuantity(p.getStockQuantity() + qty.get(p.getPublicId()));
            if (p.getStatus() == ProductStatus.OUT_OF_STOCK) {
                p.setStatus(ProductStatus.ACTIVE);
            }
        }
        o.cancel(reason);
        return saved(partnerId, WebhookEventType.ORDER_CANCELLED, o);
    }

    /**
     * @param partnerId      calling partner
     * @param id             order id
     * @param ifMatch        optional {@code If-Match}
     * @param carrier        carrier
     * @param trackingNumber tracking number
     * @return the updated order
     */
    @Transactional
    public Versioned<OrderResponse> ship(String partnerId, UUID id, String ifMatch, String carrier, String trackingNumber) {
        Order o = loadForAction(partnerId, id, ifMatch, "ship", o2 -> o2.getStatus().canShip());
        o.ship(carrier, trackingNumber);
        return saved(partnerId, WebhookEventType.ORDER_SHIPPED, o);
    }

    /**
     * @param partnerId calling partner
     * @param id        order id
     * @param ifMatch   optional {@code If-Match}
     * @return the updated order
     */
    @Transactional
    public Versioned<OrderResponse> deliver(String partnerId, UUID id, String ifMatch) {
        Order o = loadForAction(partnerId, id, ifMatch, "deliver", o2 -> o2.getStatus().canDeliver());
        o.deliver();
        return saved(partnerId, WebhookEventType.ORDER_DELIVERED, o);
    }

    // ------------------------------------------------------------------ internals

    private Versioned<OrderResponse> saved(String partnerId, WebhookEventType event, Order o) {
        Order saved = orders.saveAndFlush(o);
        audit.info("partner={} action={} order={} version={}", partnerId, event.wireName(), saved.getPublicId(), saved.getVersion());
        OrderResponse response = assembler.toResponse(saved);
        webhooks.publish(partnerId, event, response);
        return new Versioned<>(response, saved.getVersion());
    }

    private Order loadForAction(String partnerId, UUID id, String ifMatch, String action,
                                java.util.function.Predicate<Order> allowed) {
        Order o = load(partnerId, id);
        if (ifMatch != null) {
            ETags.requireMatch(ifMatch, o.getVersion());   // optional on actions; enforced when sent
        }
        if (!allowed.test(o)) {
            // 409: the request is fine, but conflicts with the order's current state.
            throw new ConflictException(ErrorCode.INVALID_ORDER_STATE,
                    "Cannot %s an order that is %s".formatted(action, o.getStatus()));
        }
        return o;
    }

    private Order load(String partnerId, UUID id) {
        return orders.findByPublicIdAndOwnerId(id, partnerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND, "Order", id));
    }

    private static void rejectDuplicateLines(List<CreateOrderRequest.Line> lines) {
        Set<UUID> seen = new HashSet<>();
        Map<Integer, String> dups = new HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            if (!seen.add(lines.get(i).productId())) {
                dups.put(i, "appears on an earlier line; combine the quantities");
            }
        }
        throwIfAny(ErrorCode.DUPLICATE_ORDER_LINE, "productId", dups);
    }

    @FunctionalInterface
    private interface LineRule {
        /** @return violation message, or {@code null} when the line passes */
        String check(int index, CreateOrderRequest.Line line);
    }

    private static void check(ErrorCode code, String field, List<CreateOrderRequest.Line> lines, LineRule rule) {
        Map<Integer, String> failures = new HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            String message = rule.check(i, lines.get(i));
            if (message != null) {
                failures.put(i, message);
            }
        }
        throwIfAny(code, field, failures);
    }

    private static void throwIfAny(ErrorCode code, String field, Map<Integer, String> failures) {
        if (failures.isEmpty()) {
            return;
        }
        List<FieldViolation> errors = failures.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(e -> new FieldViolation("items[%d].%s".formatted(e.getKey(), field), e.getValue()))
                .toList();
        throw new FieldRuleViolationException(code, "%d order line(s) rejected: %s".formatted(errors.size(), code.title()), errors);
    }
}
