package com.example.partnerapi.api.dto.webhook;

import com.example.partnerapi.webhook.WebhookEventType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * Body of every webhook request (the outbound contract).
 *
 * <pre>{@code
 * { "id": "6f1c…", "type": "order.shipped", "occurredAt": "2026-12-16T10:15:30Z", "apiVersion": "v1",
 *   "data": { "object": { …the order, exactly as GET /v1/orders/{id} returns it… } } }
 * }</pre>
 * <ul>
 *   <li><b>At-least-once</b>: the same event may arrive more than once (a retry after a lost
 *       2xx). De-duplicate on {@code id} (also sent as {@code webhook-id}).</li>
 *   <li><b>No ordering guarantee</b>: retries can overtake newer events. Compare
 *       {@code data.object.updatedAt} with what you stored, or re-fetch the resource.</li>
 *   <li><b>Fat payload</b>: the full resource is included, so most consumers need no
 *       follow-up GET; it is a snapshot as of {@code occurredAt}.</li>
 * </ul>
 *
 * @param id         event id, stable across retries
 * @param type       event type
 * @param occurredAt when the change happened
 * @param apiVersion representation version of {@code data.object}
 * @param data       event data
 */
@Schema(name = "WebhookEvent", description = "Payload POSTed to webhook endpoints")
public record WebhookEvent(UUID id, @Schema(example = "order.shipped") WebhookEventType type, Instant occurredAt,
                           @Schema(example = "v1") String apiVersion, Data data) {

    /** @param object the resource the event is about */
    @Schema(name = "WebhookEventData")
    public record Data(@Schema(description = "Order (order.*), Job (job.completed) or a ping message") Object object) {
    }
}
