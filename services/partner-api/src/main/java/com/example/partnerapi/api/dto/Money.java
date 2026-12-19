package com.example.partnerapi.api.dto;

import com.example.partnerapi.validation.ValidMoney;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;

/**
 * A monetary amount in a specific currency.
 *
 * <p>{@code amount} travels as a JSON <b>string</b> ({@code "129999.00"}): JSON numbers are
 * IEEE-754 doubles in most client languages, and {@code 0.1 + 0.2 != 0.3}. Strings keep money
 * exact end to end. Inbound, a JSON number is also accepted for convenience.
 *
 * @param amount   non-negative decimal, at most the currency's minor-unit digits
 * @param currency ISO 4217 alpha-3 code, upper case
 */
@ValidMoney
@Schema(description = "Monetary amount. `amount` is a decimal string to avoid floating-point loss.")
public record Money(
        @Schema(type = "string", example = "129999.00", pattern = "^\\d{1,15}(\\.\\d{1,4})?$")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @NotNull @DecimalMin(value = "0.00") @Digits(integer = 15, fraction = 4)
        BigDecimal amount,

        @Schema(example = "INR", pattern = "^[A-Z]{3}$")
        @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be a 3-letter upper-case ISO 4217 code")
        String currency) {

    /**
     * Builds a normalised amount: scaled to the currency's minor units
     * ({@code 129999.0000 INR} → {@code "129999.00"}), as stored values carry 4 decimals.
     *
     * @param amount   stored amount
     * @param currency ISO 4217 code
     * @return money for responses
     */
    public static Money of(BigDecimal amount, String currency) {
        int digits = Math.max(java.util.Currency.getInstance(currency).getDefaultFractionDigits(), 0);
        return new Money(amount.setScale(digits, java.math.RoundingMode.HALF_EVEN), currency);
    }
}
