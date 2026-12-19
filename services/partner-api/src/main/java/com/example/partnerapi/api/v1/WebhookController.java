package com.example.partnerapi.api.v1;

import com.example.partnerapi.api.dto.webhook.DeliveryResponse;
import com.example.partnerapi.api.dto.webhook.WebhookRequests;
import com.example.partnerapi.api.dto.webhook.WebhookResponse;
import com.example.partnerapi.security.CurrentPartner;
import com.example.partnerapi.security.Scopes;
import com.example.partnerapi.service.Versioned;
import com.example.partnerapi.web.ApiMediaTypes;
import com.example.partnerapi.webhook.WebhookDelivery;
import com.example.partnerapi.webhook.WebhookService;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code /v1/webhooks}: push notifications instead of polling.
 *
 * <pre>
 * POST   /v1/webhooks                                → 201 (+ secret, shown once)
 * GET    /v1/webhooks                                → 200 list
 * GET    /v1/webhooks/{id}                           → 200 + ETag
 * PATCH  /v1/webhooks/{id}       (If-Match)          → 200 url / events / description / enabled
 * DELETE /v1/webhooks/{id}       (If-Match)          → 204
 * POST   /v1/webhooks/{id}/rotate-secret             → 200 (+ new secret)
 * POST   /v1/webhooks/{id}/ping                      → 202 test delivery
 * GET    /v1/webhooks/{id}/deliveries                → 200 delivery log (7 days)
 * GET    /v1/webhooks/{id}/deliveries/{did}          → 200 with payload + attempts
 * POST   /v1/webhooks/{id}/deliveries/{did}/redeliver → 202
 * </pre>
 */
@RestController
@RequestMapping(path = "/v1/webhooks", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Webhooks", description = """
        Receive events by HTTPS POST. Requests are signed per Standard Webhooks (`webhook-id`, `webhook-timestamp`, \
        `webhook-signature`); verify the signature over the raw body and reject timestamps older than 5 minutes. \
        Delivery is at-least-once and unordered: de-duplicate on `webhook-id`. Answer 2xx within 5 s; anything else \
        is retried with exponential backoff for ~45 h. 50 consecutive failures, or a 410, disable the webhook.""")
@Validated
public class WebhookController {

    /**
     * Documented as required: missing → 428 problem. The binding itself stays optional so the
     * service answers with that problem rather than Spring's generic 400.
     */
    private static final String IF_MATCH_REQUIRED =
            "ETag from a previous GET (e.g. `\"3\"`). Required: missing → 428, stale → 412.";


    private final WebhookService service;

    /** @param service webhook operations */
    public WebhookController(WebhookService service) {
        this.service = service;
    }

    /**
     * @param body      endpoint and events
     * @param partnerId calling partner
     * @return 201 with the secret
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "createWebhook", summary = "Register a webhook",
            description = "The response contains the signing `secret`. It is shown **only once**; store it in your secret manager.")
    @ApiResponse(responseCode = "201", description = "Created",
            headers = {@Header(name = HttpHeaders.LOCATION, schema = @Schema(type = "string", format = "uri")),
                    @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag")})
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/UnsupportedMediaType")
    public ResponseEntity<WebhookResponse> create(@Valid @RequestBody WebhookRequests.Create body,
                                                  @CurrentPartner String partnerId) {
        Versioned<WebhookResponse> v = service.create(partnerId, body);
        return ResponseEntity.created(URI.create(v.body().links().get("self"))).eTag(v.etag())
                .cacheControl(CacheControl.noStore())                 // never cache a response carrying a secret
                .body(v.body());
    }

    /**
     * @param partnerId calling partner
     * @return all webhooks
     */
    @GetMapping
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "listWebhooks", summary = "List webhooks", description = "At most 10 per partner, so the list is not paginated.")
    public Map<String, List<WebhookResponse>> list(@CurrentPartner String partnerId) {
        return Map.of("data", service.list(partnerId));
    }

    /**
     * @param id        webhook id
     * @param partnerId calling partner
     * @return the webhook
     */
    @GetMapping("/{id}")
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "getWebhook", summary = "Get a webhook")
    @ApiResponse(responseCode = "200", description = "The webhook", headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public ResponseEntity<WebhookResponse> get(@PathVariable UUID id, @CurrentPartner String partnerId) {
        Versioned<WebhookResponse> v = service.get(partnerId, id);
        return ResponseEntity.ok().eTag(v.etag()).cacheControl(CacheControl.noCache()).body(v.body());
    }

    /**
     * @param id        webhook id
     * @param ifMatch   required ETag
     * @param patch     merge patch
     * @param partnerId calling partner
     * @return updated webhook
     */
    @PatchMapping(path = "/{id}", consumes = ApiMediaTypes.MERGE_PATCH_JSON)
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "updateWebhook", summary = "Update a webhook (JSON merge patch)",
            description = "Patchable: `url`, `events`, `description`, `enabled`. Setting `enabled: true` on a disabled webhook resumes "
                    + "delivery of pending events and clears its failure streak.")
    @ApiResponse(responseCode = "200", description = "Updated", headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "412", ref = "#/components/responses/PreconditionFailed")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    @ApiResponse(responseCode = "428", ref = "#/components/responses/PreconditionRequired")
    public ResponseEntity<WebhookResponse> patch(@PathVariable UUID id,
                                                 @Parameter(required = true, description = IF_MATCH_REQUIRED) @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                                 @RequestBody JsonNode patch, @CurrentPartner String partnerId) {
        Versioned<WebhookResponse> v = service.patch(partnerId, id, ifMatch, patch);
        return ResponseEntity.ok().eTag(v.etag()).body(v.body());
    }

    /**
     * @param id        webhook id
     * @param ifMatch   required ETag
     * @param partnerId calling partner
     * @return 204
     */
    @DeleteMapping("/{id}")
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "deleteWebhook", summary = "Delete a webhook", description = "Pending deliveries and the delivery log are deleted too.")
    @ApiResponse(responseCode = "204", description = "Deleted")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "412", ref = "#/components/responses/PreconditionFailed")
    @ApiResponse(responseCode = "428", ref = "#/components/responses/PreconditionRequired")
    public ResponseEntity<Void> delete(@PathVariable UUID id,
                                       @Parameter(required = true, description = IF_MATCH_REQUIRED) @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                       @CurrentPartner String partnerId) {
        service.delete(partnerId, id, ifMatch);
        return ResponseEntity.noContent().build();
    }

    /**
     * @param id        webhook id
     * @param partnerId calling partner
     * @return webhook with the new secret
     */
    @PostMapping("/{id}/rotate-secret")
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "rotateWebhookSecret", summary = "Rotate the signing secret",
            description = "Returns a new secret. For 24 h every delivery carries two signatures (new and old), so you can deploy "
                    + "the new secret without rejecting events.")
    @ApiResponse(responseCode = "200", description = "Rotated")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public ResponseEntity<WebhookResponse> rotate(@PathVariable UUID id, @CurrentPartner String partnerId) {
        Versioned<WebhookResponse> v = service.rotateSecret(partnerId, id);
        return ResponseEntity.ok().eTag(v.etag()).cacheControl(CacheControl.noStore()).body(v.body());
    }

    /**
     * @param id        webhook id
     * @param partnerId calling partner
     * @return 202 with the queued delivery
     */
    @PostMapping("/{id}/ping")
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "pingWebhook", summary = "Send a test event", description = "Queues a `webhook.ping` event; check the delivery log for the outcome.")
    @ApiResponse(responseCode = "202", description = "Queued")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    public ResponseEntity<DeliveryResponse> ping(@PathVariable UUID id, @CurrentPartner String partnerId) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(service.ping(partnerId, id));
    }

    /**
     * @param id        webhook id
     * @param status    status filter
     * @param limit     max entries
     * @param partnerId calling partner
     * @return delivery log
     */
    @GetMapping("/{id}/deliveries")
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "listWebhookDeliveries", summary = "Delivery log", description = "Newest first; deliveries are kept for 7 days.")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public Map<String, List<DeliveryResponse>> deliveries(
            @PathVariable UUID id,
            @Parameter(description = "Status filter", example = "FAILED") @RequestParam(required = false) List<WebhookDelivery.Status> status,
            @Parameter(description = "1-100", example = "20") @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            @CurrentPartner String partnerId) {
        return Map.of("data", service.deliveries(partnerId, id, status, limit));
    }

    /**
     * @param id         webhook id
     * @param deliveryId delivery id
     * @param partnerId  calling partner
     * @return delivery with payload
     */
    @GetMapping("/{id}/deliveries/{deliveryId}")
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "getWebhookDelivery", summary = "Get a delivery", description = "Includes the exact payload sent and every attempt.")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public DeliveryResponse delivery(@PathVariable UUID id, @PathVariable UUID deliveryId, @CurrentPartner String partnerId) {
        return service.delivery(partnerId, id, deliveryId);
    }

    /**
     * @param id         webhook id
     * @param deliveryId delivery id
     * @param partnerId  calling partner
     * @return 202
     */
    @PostMapping("/{id}/deliveries/{deliveryId}/redeliver")
    @PreAuthorize(Scopes.HAS_WEBHOOKS_MANAGE)
    @Operation(operationId = "redeliverWebhookDelivery", summary = "Redeliver an event", description = "Queues the same event (same `webhook-id`) again with a fresh retry budget.")
    @ApiResponse(responseCode = "202", description = "Queued")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    public ResponseEntity<DeliveryResponse> redeliver(@PathVariable UUID id, @PathVariable UUID deliveryId,
                                                      @CurrentPartner String partnerId) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(service.redeliver(partnerId, id, deliveryId));
    }
}
