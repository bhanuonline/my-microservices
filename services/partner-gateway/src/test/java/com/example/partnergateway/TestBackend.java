package com.example.partnergateway;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * Stand-in for partner-api and the auth server: serves a JWKS at {@code /oauth2/jwks}, records
 * every other request, and answers it with a scripted reply (default: 200 JSON echo).
 */
final class TestBackend implements AutoCloseable {

    static final String ISSUER = "http://test-issuer";

    record Seen(String method, String path, Map<String, List<String>> headers, int bodyBytes) {
        String header(String name) {
            return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name))
                    .map(e -> e.getValue().get(0)).findFirst().orElse(null);
        }
    }

    record Reply(int status, String body, Map<String, String> headers, Duration delay) {
        static Reply json(int status, String body) {
            return new Reply(status, body, Map.of("Content-Type", status >= 400 ? "application/problem+json" : "application/json"), Duration.ZERO);
        }
    }

    final List<Seen> seen = new CopyOnWriteArrayList<>();
    /** path → reply (by call); unscripted paths echo. */
    final Map<String, Function<Integer, Reply>> script = new ConcurrentHashMap<>();
    private final Map<String, Integer> calls = new ConcurrentHashMap<>();
    private final HttpServer server;
    private final RSAKey key;

    TestBackend() throws IOException, JOSEException {
        key = new RSAKeyGenerator(2048).keyID("test").generate();
        String jwks = new JWKSet(key.toPublicJWK()).toString();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/oauth2/jwks", ex -> send(ex, Reply.json(200, jwks)));
        server.createContext("/", ex -> {
            byte[] body = ex.getRequestBody().readAllBytes();
            String path = ex.getRequestURI().getPath();
            seen.add(new Seen(ex.getRequestMethod(), path, Map.copyOf(ex.getRequestHeaders()), body.length));
            int n = calls.merge(path, 1, Integer::sum);
            Function<Integer, Reply> s = script.get(path);
            send(ex, s != null ? s.apply(n) : Reply.json(200, "{\"path\":\"" + path + "\"}"));
        });
        server.start();
    }

    private static void send(HttpExchange ex, Reply r) throws IOException {
        try {
            if (!r.delay().isZero()) {
                Thread.sleep(r.delay().toMillis());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        r.headers().forEach((k, v) -> ex.getResponseHeaders().add(k, v));
        byte[] bytes = r.body() == null ? new byte[0] : r.body().getBytes(StandardCharsets.UTF_8);
        try {
            ex.sendResponseHeaders(r.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                ex.getResponseBody().write(bytes);
            }
        } catch (IOException clientGone) {
            // the gateway timed out and closed the connection: expected in timeout tests
        } finally {
            ex.close();
        }
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    List<Seen> seen(String path) {
        return seen.stream().filter(s -> s.path().equals(path)).toList();
    }

    String token(String partner) {
        return token(partner, ISSUER, "partner-api", Instant.now().plusSeconds(300), key);
    }

    String token(String partner, String issuer, String audience, Instant expiry, RSAKey signer) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(issuer).subject(partner).audience(audience)
                    .claim("client_id", partner).claim("scope", "products.read")
                    .issueTime(Date.from(expiry.minusSeconds(600))).expirationTime(Date.from(expiry)).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signer.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(signer));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    RSAKey key() {
        return key;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
