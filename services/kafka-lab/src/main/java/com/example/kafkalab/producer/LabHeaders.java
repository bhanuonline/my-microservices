package com.example.kafkalab.producer;

/** Header names used across the lab. Headers are byte[] values; we store UTF-8 strings. */
public final class LabHeaders {

    /** Set by the caller: ties all events of one business request together (logs, tracing). */
    public static final String CORRELATION_ID = "x-correlation-id";
    /** Set by the caller: lets a consumer route/skip without deserializing the payload. */
    public static final String EVENT_TYPE = "x-event-type";
    /** Set by {@link AuditProducerInterceptor}. */
    public static final String SENT_AT = "x-sent-at";
    /** Set by {@link AuditProducerInterceptor}: the producer's client.id. */
    public static final String PRODUCER = "x-producer";

    private LabHeaders() {
    }
}
