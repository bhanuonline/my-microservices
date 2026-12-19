package com.example.partnerapi.api.dto.webhook;

import com.example.partnerapi.webhook.WebhookDelivery;
import com.example.partnerapi.webhook.WebhookEventType;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One event delivery and its attempts: the delivery log.
 *
 * @param id             delivery id
 * @param eventId        event id ({@code webhook-id})
 * @param eventType      type
 * @param status         PENDING, DELIVERING, DELIVERED, FAILED
 * @param attemptCount   attempts made in the current retry cycle
 * @param nextAttemptAt  when the next attempt is due (PENDING)
 * @param createdAt      when the event was recorded
 * @param deliveredAt    when the endpoint answered 2xx
 * @param lastStatusCode last HTTP status received
 * @param lastError      last network / policy error
 * @param attempts       attempt history
 * @param payload        exact body sent (single-delivery view only)
 */
@Schema(name = "WebhookDelivery")
public record DeliveryResponse(UUID id, UUID eventId, WebhookEventType eventType, WebhookDelivery.Status status,
                               int attemptCount, Instant nextAttemptAt, Instant createdAt, Instant deliveredAt,
                               Integer lastStatusCode, String lastError, List<Attempt> attempts, JsonNode payload) {

    /**
     * @param attemptNo       1-based
     * @param attemptedAt     time
     * @param statusCode      HTTP status, absent if no response
     * @param durationMs      elapsed
     * @param error           network / policy error
     * @param responseExcerpt first 500 characters of your response
     */
    @Schema(name = "WebhookAttempt")
    public record Attempt(int attemptNo, Instant attemptedAt, Integer statusCode, long durationMs, String error,
                          String responseExcerpt) {
    }
}
