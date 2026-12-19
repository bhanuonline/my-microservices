package com.example.partnerapi.webhook;

import com.example.partnerapi.api.dto.webhook.WebhookEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Records events for delivery: the write side of the <b>transactional outbox</b>.
 *
 * <p>{@link #publish} joins the caller's transaction. Placing an order and recording
 * {@code order.placed} commit or roll back together. Sending HTTP from inside the business
 * transaction would be wrong both ways: a slow partner would hold database locks, and a
 * rollback after a successful send would announce an order that doesn't exist.
 */
@Component
public class WebhookPublisher {

    private final WebhookSubscriptionRepository subscriptions;
    private final WebhookDeliveryRepository deliveries;
    private final ObjectMapper objectMapper;

    /**
     * @param subscriptions subscription lookup
     * @param deliveries    outbox
     * @param objectMapper  payload serialisation
     */
    public WebhookPublisher(WebhookSubscriptionRepository subscriptions, WebhookDeliveryRepository deliveries,
                            ObjectMapper objectMapper) {
        this.subscriptions = subscriptions;
        this.deliveries = deliveries;
        this.objectMapper = objectMapper;
    }

    /**
     * @param ownerId partner the event concerns
     * @param type    event type
     * @param object  resource snapshot ({@code data.object})
     * @return deliveries created (0 when nobody subscribed)
     */
    @Transactional
    public int publish(String ownerId, WebhookEventType type, Object object) {
        List<WebhookSubscription> targets = subscriptions.findByOwnerIdAndStatus(ownerId, WebhookSubscription.Status.ACTIVE)
                .stream().filter(s -> s.wants(type)).toList();
        if (targets.isEmpty()) {
            return 0;
        }
        UUID eventId = UUID.randomUUID();
        String payload = envelope(eventId, type, object);
        deliveries.saveAll(targets.stream().map(s -> new WebhookDelivery(s, eventId, type, payload)).toList());
        return targets.size();
    }

    /**
     * @param subscription target (regardless of its event filter)
     * @return the queued delivery
     */
    @Transactional
    public WebhookDelivery ping(WebhookSubscription subscription) {
        UUID eventId = UUID.randomUUID();
        String payload = envelope(eventId, WebhookEventType.PING,
                java.util.Map.of("message", "Test event for webhook " + subscription.getPublicId()));
        return deliveries.save(new WebhookDelivery(subscription, eventId, WebhookEventType.PING, payload));
    }

    private String envelope(UUID eventId, WebhookEventType type, Object object) {
        try {
            return objectMapper.writeValueAsString(new WebhookEvent(eventId, type,
                    Instant.now().truncatedTo(ChronoUnit.MICROS), "v1", new WebhookEvent.Data(object)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
