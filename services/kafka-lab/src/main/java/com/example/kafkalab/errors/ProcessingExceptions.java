package com.example.kafkalab.errors;

/**
 * The two kinds of failure every consumer must tell apart.
 *
 * <ul>
 *   <li>{@link TransientProcessingException}: might work next time (timeout, DB/HTTP down, lock) → RETRY.</li>
 *   <li>{@link FatalProcessingException}: will never work (validation error, bad data, bug for this input)
 *       → do NOT retry, go straight to the DLT. Retrying only burns time and blocks the partition.</li>
 * </ul>
 */
public final class ProcessingExceptions {

    private ProcessingExceptions() {
    }

    public static class TransientProcessingException extends RuntimeException {
        public TransientProcessingException(String message) {
            super(message);
        }
    }

    public static class FatalProcessingException extends RuntimeException {
        public FatalProcessingException(String message) {
            super(message);
        }
    }
}
