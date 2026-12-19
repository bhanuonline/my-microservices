package com.example.kafkalab.web;

import java.util.concurrent.CompletionException;

import org.apache.kafka.common.config.ConfigException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.example.kafkalab.basic.BasicProducer.KafkaSendException;

/** Maps Kafka failures to RFC 7807 problem responses for every controller in the lab. */
@RestControllerAdvice
public class GlobalErrorHandler {

    private static final String HINT = "docker compose -f kafka-compose.yml up -d";

    /**
     * Explicit status errors from the services (404/409/503 …) → ProblemDetail with the reason as detail.
     * Also stops Spring from matching the exception's CAUSE against the Kafka handlers below.
     */
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public org.springframework.http.ResponseEntity<ProblemDetail> status(org.springframework.web.server.ResponseStatusException e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(e.getStatusCode(), e.getReason());
        return org.springframework.http.ResponseEntity.status(e.getStatusCode()).body(pd);
    }

    @ExceptionHandler(KafkaSendException.class)
    public ProblemDetail sendFailed(KafkaSendException e) {
        ProblemDetail pd = problem(HttpStatus.SERVICE_UNAVAILABLE, "Kafka send failed", e.getMessage());
        pd.setProperty("hint", HINT);
        return pd;
    }

    /** Invalid producer settings, e.g. enable.idempotence=true with acks=1. */
    @ExceptionHandler(ConfigException.class)
    public ProblemDetail badConfig(ConfigException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid Kafka client config", e.getMessage());
    }

    /** Kafka wraps config errors at producer construction ("Failed to construct kafka producer"). */
    @ExceptionHandler(org.apache.kafka.common.KafkaException.class)
    public ProblemDetail kafka(org.apache.kafka.common.KafkaException e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        if (root instanceof ConfigException ce) {
            return badConfig(ce);
        }
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Kafka error", root.getMessage());
    }

    /** Futures returned from controllers can complete with a wrapped exception. */
    @ExceptionHandler(CompletionException.class)
    public ProblemDetail completion(CompletionException e) {
        if (e.getCause() instanceof KafkaSendException kse) {
            return sendFailed(kse);
        }
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Kafka error", String.valueOf(e.getCause()));
    }

    /** A command rejected by business rules (e.g. Phase 7 overdraft) — no event was written. */
    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail conflict(IllegalStateException e) {
        return problem(HttpStatus.CONFLICT, "Command rejected", e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail badRequest(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "Bad request", e.getMessage());
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(title);
        return pd;
    }
}
