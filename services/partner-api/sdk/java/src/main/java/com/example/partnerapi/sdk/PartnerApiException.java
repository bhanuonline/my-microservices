package com.example.partnerapi.sdk;

/** Base of every exception the SDK throws (unchecked). */
public class PartnerApiException extends RuntimeException {

    /** @param message message */
    public PartnerApiException(String message) {
        super(message);
    }

    /**
     * @param message message
     * @param cause   cause
     */
    public PartnerApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
