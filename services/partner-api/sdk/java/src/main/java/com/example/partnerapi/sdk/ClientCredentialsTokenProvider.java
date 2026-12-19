package com.example.partnerapi.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * OAuth 2.0 client credentials (RFC 6749 §4.4), cached until shortly before expiry.
 * <p>
 * One token is shared by all threads; only one thread refreshes at a time. The token is
 * renewed {@code 30 s} before {@code expires_in}, so a request never leaves with a token that
 * expires in flight. A 401 calls {@link #invalidate()} and the request is sent again once.
 */
public final class ClientCredentialsTokenProvider implements TokenProvider {

    private static final Duration SKEW = Duration.ofSeconds(30);

    private final URI tokenUrl;
    private final String authorization;
    private final String scope;
    private final HttpClient http;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    private String token;
    private Instant refreshAt = Instant.MIN;

    /**
     * @param tokenUrl     token endpoint, e.g. {@code https://auth.example.com/oauth2/token}
     * @param clientId     your client id
     * @param clientSecret your client secret
     * @param scope        space-separated scopes, or null for the client's default scopes
     */
    public ClientCredentialsTokenProvider(URI tokenUrl, String clientId, String clientSecret, String scope) {
        this(tokenUrl, clientId, clientSecret, scope, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(), Clock.systemUTC());
    }

    ClientCredentialsTokenProvider(URI tokenUrl, String clientId, String clientSecret, String scope, HttpClient http, Clock clock) {
        this.tokenUrl = tokenUrl;
        this.authorization = "Basic " + Base64.getEncoder().encodeToString(
                (enc(clientId) + ":" + enc(clientSecret)).getBytes(StandardCharsets.UTF_8));
        this.scope = scope;
        this.http = http;
        this.clock = clock;
    }

    @Override
    public synchronized String token() {
        if (token == null || !clock.instant().isBefore(refreshAt)) {
            fetch();
        }
        return token;
    }

    @Override
    public synchronized void invalidate() {
        token = null;
    }

    private void fetch() {
        String form = "grant_type=client_credentials" + (scope == null ? "" : "&scope=" + enc(scope));
        HttpRequest request = HttpRequest.newBuilder(tokenUrl)
                .header("Authorization", authorization)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new PartnerApiException("Token request failed with HTTP " + response.statusCode() + ": " + response.body());
            }
            JsonNode body = json.readTree(response.body());
            token = body.path("access_token").asText(null);
            if (token == null) {
                throw new PartnerApiException("Token response has no access_token");
            }
            long expiresIn = body.path("expires_in").asLong(300);
            refreshAt = clock.instant().plusSeconds(expiresIn).minus(SKEW);
        } catch (IOException e) {
            throw new PartnerApiException("Token request failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PartnerApiException("Interrupted while fetching a token", e);
        }
    }

    /** RFC 6749 §2.3.1: client id and secret are form-encoded before Basic encoding. */
    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
