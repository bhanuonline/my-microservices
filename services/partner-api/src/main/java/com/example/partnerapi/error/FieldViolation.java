package com.example.partnerapi.error;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One invalid input value, reported inside the {@code errors} array of a problem response.
 *
 * <p>{@code rejectedValue} is deliberately <b>not</b> part of this type: echoing raw input
 * back risks reflecting secrets or personal data into logs and client-side error trackers.
 *
 * @param field   location of the bad value: a JSON path for bodies ({@code price.amount},
 *                {@code items[0].qty}) or the parameter name for query/header input
 * @param message what is wrong, phrased for a developer reading the response
 */
@Schema(description = "A single invalid field or parameter")
public record FieldViolation(
        @Schema(example = "price.amount") String field,
        @Schema(example = "must be greater than or equal to 0") String message) {
}
