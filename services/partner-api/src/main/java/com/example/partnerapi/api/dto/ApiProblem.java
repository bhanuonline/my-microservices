package com.example.partnerapi.api.dto;

import com.example.partnerapi.error.FieldViolation;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

/**
 * <b>Documentation-only</b> schema of the RFC 9457 error body. At runtime the body is a Spring
 * {@code ProblemDetail}; this record exists so the OpenAPI document shows the exact members,
 * including our extensions, instead of an opaque map.
 *
 * @param type      URI identifying the problem type; links to the error catalogue
 * @param title     short summary, constant per type
 * @param status    HTTP status code
 * @param detail    explanation of this occurrence
 * @param instance  request path that produced the error
 * @param errorCode stable machine-readable code from the catalogue
 * @param traceId   correlation id, also returned as {@code X-Request-Id}
 * @param timestamp when the error occurred, UTC
 * @param errors    per-field problems, present for validation errors
 */
@Schema(name = "Problem", description = "RFC 9457 problem details (application/problem+json)")
public record ApiProblem(
        @Schema(example = "https://api.example.com/problems/validation-failed") String type,
        @Schema(example = "Validation failed") String title,
        @Schema(example = "422") int status,
        @Schema(example = "1 field(s) failed validation") String detail,
        @Schema(example = "/v1/products") String instance,
        @Schema(example = "GEN-422-001") String errorCode,
        @Schema(example = "6c4f8c7e-2b1a-4e4b-9f53-9a1f0d1b2c3d") String traceId,
        @Schema(example = "2026-12-16T10:15:30Z") Instant timestamp,
        List<FieldViolation> errors) {
}
