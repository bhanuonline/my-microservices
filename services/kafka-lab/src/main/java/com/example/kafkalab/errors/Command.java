package com.example.kafkalab.errors;

import java.util.Locale;
import java.util.UUID;

/**
 * Test message telling the listener how to behave. Wire format: {@code BEHAVIOR:failTimes:id}.
 *
 * <ul>
 *   <li>{@code OK} — succeeds</li>
 *   <li>{@code TRANSIENT:n} — fails the first n attempts (transient), then succeeds</li>
 *   <li>{@code ALWAYS} — fails (transient) until the "bug" is fixed via {@code POST /kafka/errors/bug?fixed=true}</li>
 *   <li>{@code FATAL} — non-retryable failure → DLT on the first attempt</li>
 * </ul>
 */
public record Command(Behavior behavior, int failTimes, String id) {

    public enum Behavior { OK, TRANSIENT, ALWAYS, FATAL }

    /** Accepts "TRANSIENT:2", "ok", "FATAL" (id generated). */
    public static Command fromSpec(String spec) {
        String[] parts = spec.trim().split(":");
        Behavior b;
        try {
            b = Behavior.valueOf(parts[0].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown behavior '" + parts[0] + "'; use OK, TRANSIENT:n, ALWAYS, FATAL");
        }
        int n = parts.length > 1 ? Integer.parseInt(parts[1]) : (b == Behavior.TRANSIENT ? 1 : 0);
        return new Command(b, n, UUID.randomUUID().toString().substring(0, 8));
    }

    public static Command parse(String value) {
        String[] p = value.split(":", 3);
        if (p.length != 3) {
            throw new ProcessingExceptions.FatalProcessingException("Malformed command: " + value);
        }
        return new Command(Behavior.valueOf(p[0]), Integer.parseInt(p[1]), p[2]);
    }

    public String wire() {
        return behavior + ":" + failTimes + ":" + id;
    }
}
