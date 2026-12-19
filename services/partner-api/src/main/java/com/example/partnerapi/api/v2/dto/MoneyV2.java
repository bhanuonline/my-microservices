package com.example.partnerapi.api.v2.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * v2 money: an <b>integer</b> number of the currency's minor units ({@code 1250} INR = ₹12.50,
 * {@code 1250} JPY = ¥1250).
 * <p>
 * Why it changed (breaking, hence v2): v1's decimal string is exact, but every client had to
 * parse it with a decimal library, and partners repeatedly sent {@code "12.5"} vs {@code "12.50"}
 * or used floats. An integer is exact in every language with no parsing, and is what payment
 * providers and most ERPs already store. The conversion is lossless: v1 already limits amounts
 * to the currency's minor-unit digits.
 *
 * @param amountMinor amount in minor units
 * @param currency    ISO 4217 code
 */
@Schema(name = "Money", description = "Amount in the currency's **minor units** (integer): 1250 INR = ₹12.50, 1250 JPY = ¥1250.")
public record MoneyV2(
        @Schema(example = "12999900", description = "Integer amount in minor units (cents, paise…)")
        @NotNull @PositiveOrZero @Max(999_999_999_999_999L)
        Long amountMinor,
        @Schema(example = "INR", pattern = "^[A-Z]{3}$")
        @NotNull @IsoCurrency
        String currency) {
}
