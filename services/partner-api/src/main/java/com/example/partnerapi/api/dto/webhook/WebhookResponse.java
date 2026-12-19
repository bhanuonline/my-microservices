package com.example.partnerapi.api.dto.webhook;

import com.example.partnerapi.webhook.WebhookEventType;
import com.example.partnerapi.webhook.WebhookSubscription;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A webhook subscription.
 *
 * @param id                      subscription id
 * @param url                     endpoint
 * @param events                  subscribed event types
 * @param description             free text
 * @param status                  ACTIVE or DISABLED
 * @param disabledReason          why it was disabled (e.g. repeated failures)
 * @param secret                  signing secret; returned <b>only</b> on create and rotate
 * @param previousSecretExpiresAt after a rotation: until when the old secret also signs
 * @param createdAt               creation time
 * @param updatedAt               last change
 * @param links                   related endpoints
 */
@Schema(name = "Webhook")
public record WebhookResponse(
        UUID id,
        String url,
        List<WebhookEventType> events,
        String description,
        WebhookSubscription.Status status,
        String disabledReason,
        @Schema(description = "Only present in the create and rotate-secret responses. Store it securely: it cannot be read again.",
                example = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw")
        String secret,
        Instant previousSecretExpiresAt,
        Instant createdAt,
        Instant updatedAt,
        Map<String, String> links) {
}
