package com.example.partnerapi.service;

import com.example.partnerapi.api.dto.Money;
import com.example.partnerapi.api.dto.order.OrderResponse;
import com.example.partnerapi.api.dto.order.PostalAddress;
import com.example.partnerapi.domain.Order;
import com.example.partnerapi.domain.OrderStatus;
import com.example.partnerapi.domain.ShippingAddress;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds {@link OrderResponse}s, including state-dependent action links.
 *
 * <p>Hand-written rather than MapStruct: the interesting part is not field copying but the
 * links, which depend on the order's state ({@code cancel} only while {@code PLACED} ...).
 * Must be called inside a transaction (lines are loaded lazily). Within a web request links are
 * absolute (public host from {@code X-Forwarded-*}); outside one they are path-only.
 */
@Component
public class OrderAssembler {

    /**
     * @param o order with its lines
     * @return client representation
     */
    public OrderResponse toResponse(Order o) {
        String currency = o.getCurrency();
        return new OrderResponse(
                o.getPublicId(),
                o.getExternalReference(),
                o.getStatus(),
                o.getItems().stream().map(i -> new OrderResponse.Line(i.getLineNo(), i.getProductId(), i.getSku(),
                        i.getName(), i.getQuantity(), Money.of(i.getUnitAmount(), currency),
                        Money.of(i.getLineAmount(), currency))).toList(),
                Money.of(o.getTotalAmount(), currency),
                toDto(o.getShippingAddress()),
                o.getShippedAt() == null ? null
                        : new OrderResponse.Shipment(o.getCarrier(), o.getTrackingNumber(), o.getShippedAt()),
                o.getCancelledAt() == null ? null
                        : new OrderResponse.Cancellation(o.getCancelReason(), o.getCancelledAt()),
                o.getCreatedAt(),
                o.getUpdatedAt(),
                o.getDeliveredAt(),
                links(o));
    }

    private static Map<String, String> links(Order o) {
        // Absolute inside an HTTP request; path-only from background work (jobs, schedulers).
        String base = RequestContextHolder.getRequestAttributes() == null ? ""
                : ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        String self = base + "/v1/orders/" + o.getPublicId();
        Map<String, String> links = new LinkedHashMap<>();
        links.put("self", self);
        OrderStatus s = o.getStatus();
        if (s.canCancel()) {
            links.put("cancel", self + "/cancel");
        }
        if (s.canShip()) {
            links.put("ship", self + "/ship");
        }
        if (s.canDeliver()) {
            links.put("deliver", self + "/deliver");
        }
        return links;
    }

    /**
     * @param a domain address
     * @return DTO
     */
    static PostalAddress toDto(ShippingAddress a) {
        return new PostalAddress(a.recipient(), a.line1(), a.line2(), a.city(), a.postalCode(), a.country());
    }

    /**
     * @param a DTO
     * @return domain address
     */
    static ShippingAddress toDomain(PostalAddress a) {
        return new ShippingAddress(a.recipient(), a.line1(), a.line2(), a.city(), a.postalCode(), a.country());
    }
}
