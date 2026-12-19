package com.example.partnerapi.api.dto.order;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Delivery address, in requests and responses.
 *
 * @param recipient  name on the parcel
 * @param line1      street line
 * @param line2      optional second line
 * @param city       city
 * @param postalCode postal / ZIP code
 * @param country    ISO 3166-1 alpha-2 code, upper case
 */
@Schema(description = "Delivery address")
public record PostalAddress(
        @Schema(example = "Asha Verma") @NotBlank @Size(max = 100) String recipient,
        @Schema(example = "221B MG Road") @NotBlank @Size(max = 200) String line1,
        @Size(max = 200) String line2,
        @Schema(example = "Bengaluru") @NotBlank @Size(max = 100) String city,
        @Schema(example = "560001") @NotBlank @Pattern(regexp = "[A-Za-z0-9 -]{3,20}", message = "must be 3-20 letters, digits, spaces or dashes") String postalCode,
        @Schema(example = "IN") @NotBlank @Pattern(regexp = "[A-Z]{2}", message = "must be an ISO 3166-1 alpha-2 code") String country) {
}
