package com.example.partnerapi.api.dto.webhook;

import com.example.partnerapi.webhook.WebhookEventType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Request bodies of {@code /v1/webhooks}. */
public final class WebhookRequests {

    private WebhookRequests() {
    }

    /**
     * @param url         https endpoint on a public address
     * @param events      event types to receive
     * @param description free text, e.g. which system receives it
     */
    @Schema(name = "CreateWebhookRequest")
    public record Create(
            @Schema(example = "https://hooks.acme.example/partner-api") @NotBlank @Size(max = 2000) String url,
            @Schema(example = "[\"order.placed\",\"order.shipped\"]") @NotEmpty @Size(max = 10) Set<@NotNull WebhookEventType> events,
            @Schema(example = "ERP integration") @Size(max = 200) String description) {
    }

    /**
     * Target of a JSON merge patch ({@code PATCH /v1/webhooks/{id}}).
     *
     * @param url         endpoint
     * @param events      event types
     * @param description free text
     * @param enabled     {@code false} pauses deliveries; {@code true} resumes and clears a failure streak
     */
    @Schema(name = "UpdateWebhookRequest")
    public record Update(
            @NotBlank @Size(max = 2000) String url,
            @NotEmpty @Size(max = 10) Set<@NotNull WebhookEventType> events,
            @Size(max = 200) String description,
            @NotNull Boolean enabled) {
    }
}
