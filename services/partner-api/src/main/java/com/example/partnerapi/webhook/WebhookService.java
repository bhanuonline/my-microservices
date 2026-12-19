package com.example.partnerapi.webhook;

import com.example.partnerapi.api.dto.webhook.DeliveryResponse;
import com.example.partnerapi.api.dto.webhook.WebhookRequests;
import com.example.partnerapi.api.dto.webhook.WebhookResponse;
import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.BadRequestException;
import com.example.partnerapi.error.Exceptions.BusinessRuleViolationException;
import com.example.partnerapi.error.Exceptions.ConflictException;
import com.example.partnerapi.error.Exceptions.FieldRuleViolationException;
import com.example.partnerapi.error.Exceptions.RequestValidationException;
import com.example.partnerapi.error.Exceptions.ResourceNotFoundException;
import com.example.partnerapi.error.FieldViolation;
import com.example.partnerapi.error.JsonPaths;
import com.example.partnerapi.service.JsonMergePatch;
import com.example.partnerapi.service.Versioned;
import com.example.partnerapi.web.ETags;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Webhook subscription management and the delivery log, scoped to the calling partner.
 */
@Service
@Transactional(readOnly = true)
public class WebhookService {

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    private final WebhookSubscriptionRepository subscriptions;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookPublisher publisher;
    private final SecretCipher cipher;
    private final UrlGuard guard;
    private final Validator validator;
    private final ObjectMapper objectMapper;
    private final PartnerApiProperties.Webhooks config;

    /**
     * @param subscriptions subscriptions
     * @param deliveries    delivery log
     * @param publisher     ping events
     * @param cipher        secret encryption
     * @param guard         SSRF policy
     * @param validator     patch validation
     * @param objectMapper  merge patch
     * @param properties    limits
     */
    public WebhookService(WebhookSubscriptionRepository subscriptions, WebhookDeliveryRepository deliveries,
                          WebhookPublisher publisher, SecretCipher cipher, UrlGuard guard, Validator validator,
                          ObjectMapper objectMapper, PartnerApiProperties properties) {
        this.subscriptions = subscriptions;
        this.deliveries = deliveries;
        this.publisher = publisher;
        this.cipher = cipher;
        this.guard = guard;
        this.validator = validator;
        this.objectMapper = objectMapper;
        this.config = properties.webhooks();
    }

    /**
     * @param partnerId owner
     * @param request   validated body
     * @return the subscription <b>with its secret</b> (shown once)
     */
    @Transactional
    public Versioned<WebhookResponse> create(String partnerId, WebhookRequests.Create request) {
        if (subscriptions.countByOwnerId(partnerId) >= config.maxPerPartner()) {
            throw new BusinessRuleViolationException(ErrorCode.TOO_MANY_WEBHOOKS,
                    "At most %d webhooks per partner; delete one first".formatted(config.maxPerPartner()));
        }
        checkUrl(request.url());
        checkEvents(request.events());
        WebhookSubscription sub = new WebhookSubscription(partnerId, request.url(), request.events(), request.description());
        String secret = WebhookSignature.newSecret();
        sub.rotateSecret(cipher.encrypt(secret, sub.getPublicId().toString()), null);
        WebhookSubscription saved = subscriptions.saveAndFlush(sub);
        audit.info("partner={} action=webhook.create webhook={} host={}", partnerId, saved.getPublicId(), host(saved.getUrl()));
        return new Versioned<>(toResponse(saved, secret), saved.getVersion());
    }

    /**
     * @param partnerId owner
     * @return all subscriptions
     */
    public List<WebhookResponse> list(String partnerId) {
        return subscriptions.findByOwnerIdOrderByCreatedAtAsc(partnerId).stream().map(s -> toResponse(s, null)).toList();
    }

    /**
     * @param partnerId owner
     * @param id        subscription
     * @return it, with version
     */
    public Versioned<WebhookResponse> get(String partnerId, UUID id) {
        WebhookSubscription s = load(partnerId, id);
        return new Versioned<>(toResponse(s, null), s.getVersion());
    }

    /**
     * JSON merge patch over {@code {url, events, description, enabled}}.
     *
     * @param partnerId owner
     * @param id        subscription
     * @param ifMatch   required ETag
     * @param patch     merge patch
     * @return updated subscription
     */
    @Transactional
    public Versioned<WebhookResponse> patch(String partnerId, UUID id, String ifMatch, JsonNode patch) {
        if (patch == null || !patch.isObject()) {
            throw new BadRequestException(ErrorCode.MALFORMED_REQUEST, "A merge patch must be a JSON object");
        }
        WebhookSubscription s = load(partnerId, id);
        ETags.requireMatch(ifMatch, s.getVersion());
        WebhookRequests.Update current = new WebhookRequests.Update(s.getUrl(), s.getEvents(), s.getDescription(),
                s.getStatus() == WebhookSubscription.Status.ACTIVE);
        WebhookRequests.Update merged = toUpdate(JsonMergePatch.apply(objectMapper.valueToTree(current), patch));
        Set<ConstraintViolation<WebhookRequests.Update>> violations = validator.validate(merged);
        if (!violations.isEmpty()) {
            throw new RequestValidationException(violations.stream()
                    .map(v -> new FieldViolation(v.getPropertyPath().toString(), v.getMessage()))
                    .sorted(Comparator.comparing(FieldViolation::field)).toList());
        }
        if (!merged.url().equals(s.getUrl())) {
            checkUrl(merged.url());
            s.setUrl(merged.url());
        }
        checkEvents(merged.events());
        s.setEvents(merged.events());
        s.setDescription(merged.description());
        if (merged.enabled() && s.getStatus() == WebhookSubscription.Status.DISABLED) {
            s.enable();
        } else if (!merged.enabled() && s.getStatus() == WebhookSubscription.Status.ACTIVE) {
            s.disable("Disabled by partner");
        }
        WebhookSubscription saved = subscriptions.saveAndFlush(s);
        audit.info("partner={} action=webhook.update webhook={} status={}", partnerId, id, saved.getStatus());
        return new Versioned<>(toResponse(saved, null), saved.getVersion());
    }

    /**
     * @param partnerId owner
     * @param id        subscription
     * @param ifMatch   required ETag
     */
    @Transactional
    public void delete(String partnerId, UUID id, String ifMatch) {
        WebhookSubscription s = load(partnerId, id);
        ETags.requireMatch(ifMatch, s.getVersion());
        subscriptions.delete(s);
        audit.info("partner={} action=webhook.delete webhook={}", partnerId, id);
    }

    /**
     * Issues a new secret. The previous one keeps signing (as a second signature) for the
     * overlap period, so the receiver can deploy the new secret without losing events.
     *
     * @param partnerId owner
     * @param id        subscription
     * @return subscription with the new secret
     */
    @Transactional
    public Versioned<WebhookResponse> rotateSecret(String partnerId, UUID id) {
        WebhookSubscription s = load(partnerId, id);
        String secret = WebhookSignature.newSecret();
        s.rotateSecret(cipher.encrypt(secret, s.getPublicId().toString()), Instant.now().plus(config.secretOverlap()));
        WebhookSubscription saved = subscriptions.saveAndFlush(s);
        audit.info("partner={} action=webhook.rotate-secret webhook={}", partnerId, id);
        return new Versioned<>(toResponse(saved, secret), saved.getVersion());
    }

    /**
     * @param partnerId owner
     * @param id        subscription
     * @return the queued ping delivery
     */
    @Transactional
    public DeliveryResponse ping(String partnerId, UUID id) {
        WebhookSubscription s = load(partnerId, id);
        if (s.getStatus() != WebhookSubscription.Status.ACTIVE) {
            throw new ConflictException(ErrorCode.WEBHOOK_DISABLED, "Enable the webhook before pinging it");
        }
        return toDelivery(publisher.ping(s), false);
    }

    /**
     * @param partnerId owner
     * @param id        subscription
     * @param statuses  filter; empty = all
     * @param limit     max entries
     * @return newest deliveries first
     */
    public List<DeliveryResponse> deliveries(String partnerId, UUID id, List<WebhookDelivery.Status> statuses, int limit) {
        WebhookSubscription s = load(partnerId, id);
        List<WebhookDelivery.Status> filter = statuses == null || statuses.isEmpty()
                ? List.of(WebhookDelivery.Status.values()) : statuses;
        return deliveries.findBySubscriptionAndStatusInOrderByCreatedAtDescIdDesc(s, filter, Limit.of(limit))
                .stream().map(d -> toDelivery(d, false)).toList();
    }

    /**
     * @param partnerId  owner
     * @param id         subscription
     * @param deliveryId delivery
     * @return the delivery with payload and attempts
     */
    public DeliveryResponse delivery(String partnerId, UUID id, UUID deliveryId) {
        return toDelivery(loadDelivery(partnerId, id, deliveryId), true);
    }

    /**
     * Queues a delivery again with a fresh retry budget (e.g. after fixing the endpoint).
     *
     * @param partnerId  owner
     * @param id         subscription
     * @param deliveryId delivery
     * @return the rescheduled delivery
     */
    @Transactional
    public DeliveryResponse redeliver(String partnerId, UUID id, UUID deliveryId) {
        WebhookDelivery d = loadDelivery(partnerId, id, deliveryId);
        if (deliveries.resetForRedelivery(d.getId(), Instant.now()) == 0) {
            throw new ConflictException(ErrorCode.DELIVERY_IN_PROGRESS, "The delivery is being sent right now; check again shortly");
        }
        audit.info("partner={} action=webhook.redeliver webhook={} delivery={}", partnerId, id, deliveryId);
        return toDelivery(deliveries.findById(d.getId()).orElseThrow(), false);
    }

    // ------------------------------------------------------------------ internals

    private WebhookSubscription load(String partnerId, UUID id) {
        return subscriptions.findByPublicIdAndOwnerId(id, partnerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.WEBHOOK_NOT_FOUND, "Webhook", id));
    }

    private WebhookDelivery loadDelivery(String partnerId, UUID id, UUID deliveryId) {
        return deliveries.findByPublicIdAndSubscription(deliveryId, load(partnerId, id))
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DELIVERY_NOT_FOUND, "Delivery", deliveryId));
    }

    private void checkUrl(String url) {
        String problem = guard.check(url);
        if (problem != null) {
            throw new FieldRuleViolationException(ErrorCode.INVALID_WEBHOOK_URL, "The webhook URL " + problem,
                    List.of(new FieldViolation("url", problem)));
        }
    }

    private static void checkEvents(Set<WebhookEventType> events) {
        if (events.contains(WebhookEventType.PING)) {
            throw new FieldRuleViolationException(ErrorCode.VALIDATION_FAILED, "1 field(s) failed validation",
                    List.of(new FieldViolation("events", "webhook.ping is sent on request only and cannot be subscribed")));
        }
    }

    private WebhookRequests.Update toUpdate(JsonNode merged) {
        try {
            return objectMapper.treeToValue(merged, WebhookRequests.Update.class);
        } catch (UnrecognizedPropertyException e) {
            throw new BadRequestException(ErrorCode.UNKNOWN_FIELD, JsonPaths.of(e), "is not a recognised field");
        } catch (MismatchedInputException e) {
            throw new BadRequestException(ErrorCode.MALFORMED_REQUEST, JsonPaths.of(e), "has an invalid value or type");
        } catch (JsonProcessingException e) {
            throw new BadRequestException(ErrorCode.MALFORMED_REQUEST, "The merge patch could not be applied");
        }
    }

    private WebhookResponse toResponse(WebhookSubscription s, String secret) {
        String self = baseUrl() + "/v1/webhooks/" + s.getPublicId();
        Map<String, String> links = new LinkedHashMap<>();
        links.put("self", self);
        links.put("deliveries", self + "/deliveries");
        links.put("ping", self + "/ping");
        links.put("rotateSecret", self + "/rotate-secret");
        Instant prevExpiry = s.getPreviousSecretExpiresAt() != null && s.getPreviousSecretExpiresAt().isAfter(Instant.now())
                ? s.getPreviousSecretExpiresAt() : null;
        return new WebhookResponse(s.getPublicId(), s.getUrl(),
                s.getEvents().stream().sorted(Comparator.comparing(WebhookEventType::wireName)).toList(),
                s.getDescription(), s.getStatus(), s.getDisabledReason(), secret, prevExpiry,
                s.getCreatedAt(), s.getUpdatedAt(), links);
    }

    private DeliveryResponse toDelivery(WebhookDelivery d, boolean withPayload) {
        JsonNode payload = null;
        if (withPayload) {
            try {
                payload = objectMapper.readTree(d.getPayload());
            } catch (JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
        }
        return new DeliveryResponse(d.getPublicId(), d.getEventId(), d.getEventType(), d.getStatus(), d.getAttemptCount(),
                d.getStatus() == WebhookDelivery.Status.PENDING ? d.getNextAttemptAt() : null,
                d.getCreatedAt(), d.getDeliveredAt(), d.getLastStatusCode(), d.getLastError(),
                d.getId() == null ? List.of() : d.getAttempts().stream().map(a -> new DeliveryResponse.Attempt(a.getAttemptNo(),
                        a.getAttemptedAt(), a.getStatusCode(), a.getDurationMs(), a.getError(), a.getResponseExcerpt())).toList(),
                payload);
    }

    private static String baseUrl() {
        return RequestContextHolder.getRequestAttributes() == null ? ""
                : ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
    }

    private static String host(String url) {
        try {
            return java.net.URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return "?";
        }
    }
}
