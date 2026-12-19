package com.example.partnerapi.sdk;

/** Supplies access tokens. Implementations must be thread-safe. */
public interface TokenProvider {

    /** @return a currently valid access token */
    String token();

    /** Called after a 401: drop any cached token so the next {@link #token()} fetches a new one. */
    default void invalidate() {
    }

    /**
     * @param token a token you obtained yourself (tests, short scripts)
     * @return a provider that always returns it
     */
    static TokenProvider of(String token) {
        return () -> token;
    }
}
