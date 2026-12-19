package com.example.partnerapi.sdk;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import java.io.IOException;
import java.io.InputStream;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The SDK's HTTP pipeline. Every generated call goes through {@link #send}, which adds:
 * <ul>
 *   <li>{@code Authorization: Bearer} from the {@link TokenProvider}, fetched per attempt, and
 *       one transparent retry after a 401 with a fresh token;</li>
 *   <li>{@code User-Agent} and an {@code X-Request-Id} shared by all attempts of one call
 *       (quote it to support: it is the problem's {@code traceId});</li>
 *   <li>retries per {@link RetryPolicy}, only for requests that are safe to repeat;</li>
 *   <li>one {@link DeprecationNotice} per deprecated endpoint.</li>
 * </ul>
 * Only the synchronous {@code send} is decorated; the generated clients use nothing else.
 */
final class SdkHttpClient extends HttpClient {

    /** Waits between attempts (replaced in tests). */
    interface Sleeper {
        void sleep(Duration d) throws InterruptedException;
    }

    static final String USER_AGENT = "partner-api-java-sdk/1.0.0";
    private static final Set<Integer> RETRY_STATUS = Set.of(429, 502, 503, 504);
    private static final Pattern ID = Pattern.compile("/[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}(?=/|$)");

    private final HttpClient delegate;
    private final TokenProvider tokens;
    private final RetryPolicy retry;
    private final Consumer<DeprecationNotice> onDeprecation;
    private final Sleeper sleeper;
    private final Set<String> announced = ConcurrentHashMap.newKeySet();

    SdkHttpClient(HttpClient delegate, TokenProvider tokens, RetryPolicy retry, Consumer<DeprecationNotice> onDeprecation, Sleeper sleeper) {
        this.delegate = delegate;
        this.tokens = tokens;
        this.retry = retry;
        this.onDeprecation = onDeprecation;
        this.sleeper = sleeper;
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) throws IOException, InterruptedException {
        boolean repeatable = safeToRepeat(request);
        String requestId = request.headers().firstValue("X-Request-Id").orElseGet(() -> UUID.randomUUID().toString());
        boolean refreshedToken = false;
        int attempt = 1;
        while (true) {
            HttpRequest r = decorate(request, requestId);
            HttpResponse<T> response;
            try {
                response = delegate.send(r, handler);
            } catch (IOException e) {
                if (repeatable && attempt < retry.maxAttempts()) {
                    sleeper.sleep(backoff(attempt, Optional.empty()));
                    attempt++;
                    continue;
                }
                throw e;
            }
            int status = response.statusCode();
            if (status == 401 && !refreshedToken && tokens != null) {
                discard(response);
                tokens.invalidate();                     // expired or revoked: one retry with a new token
                refreshedToken = true;
                continue;
            }
            if (repeatable && RETRY_STATUS.contains(status) && attempt < retry.maxAttempts()) {
                Duration wait = backoff(attempt, response.headers().firstValue("Retry-After"));
                discard(response);
                sleeper.sleep(wait);
                attempt++;
                continue;
            }
            announceDeprecation(r, response);
            return response;
        }
    }

    /**
     * Safe to send twice: reads, deletes, conditional writes (a duplicate fails with 412 rather
     * than applying twice) and anything carrying an {@code Idempotency-Key}.
     */
    static boolean safeToRepeat(HttpRequest r) {
        return switch (r.method()) {
            case "GET", "HEAD", "OPTIONS", "DELETE", "PUT" -> true;
            case "PATCH" -> r.headers().firstValue("If-Match").isPresent();
            case "POST" -> r.headers().firstValue("Idempotency-Key").isPresent();
            default -> false;
        };
    }

    private HttpRequest decorate(HttpRequest request, String requestId) {
        HttpRequest.Builder b = HttpRequest.newBuilder(request, (name, value) ->
                !name.equalsIgnoreCase("Authorization") && !name.equalsIgnoreCase("User-Agent") && !name.equalsIgnoreCase("X-Request-Id"));
        if (tokens != null) {
            b.header("Authorization", "Bearer " + tokens.token());
        }
        return b.header("User-Agent", USER_AGENT).header("X-Request-Id", requestId).build();
    }

    Duration backoff(int attempt, Optional<String> retryAfter) {
        Optional<Duration> serverSays = retryAfter.flatMap(SdkHttpClient::parseRetryAfter);
        if (serverSays.isPresent()) {
            return min(serverSays.get(), retry.maxDelay());
        }
        long cap = Math.min(retry.maxDelay().toMillis(), retry.baseDelay().toMillis() << Math.min(attempt - 1, 20));
        return Duration.ofMillis(cap <= 0 ? 0 : ThreadLocalRandom.current().nextLong(cap + 1));   // full jitter
    }

    static Optional<Duration> parseRetryAfter(String value) {
        try {
            return Optional.of(Duration.ofSeconds(Math.max(0, Long.parseLong(value.trim()))));
        } catch (NumberFormatException e) {
            try {
                Instant at = ZonedDateTime.parse(value.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                Duration d = Duration.between(Instant.now(), at);
                return Optional.of(d.isNegative() ? Duration.ZERO : d);
            } catch (RuntimeException ignored) {
                return Optional.empty();
            }
        }
    }

    private void announceDeprecation(HttpRequest request, HttpResponse<?> response) {
        Optional<String> deprecation = response.headers().firstValue("Deprecation");
        if (deprecation.isEmpty() || onDeprecation == null) {
            return;
        }
        String path = ID.matcher(request.uri().getPath()).replaceAll("/{id}");
        if (announced.add(request.method() + " " + path)) {
            String link = response.headers().allValues("Link").stream().filter(l -> l.contains("rel=\"deprecation\""))
                    .map(l -> l.substring(l.indexOf('<') + 1, l.indexOf('>'))).findFirst().orElse(null);
            onDeprecation.accept(new DeprecationNotice(request.method(), path, deprecation.get(),
                    response.headers().firstValue("Sunset").orElse(null), link));
        }
    }

    private static void discard(HttpResponse<?> response) {
        if (response.body() instanceof InputStream in) {
            try {
                in.close();
            } catch (IOException ignored) {
                // nothing to do
            }
        }
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    // ---------------------------------------------------------------- plain delegation

    @Override public Optional<CookieHandler> cookieHandler() { return delegate.cookieHandler(); }
    @Override public Optional<Duration> connectTimeout() { return delegate.connectTimeout(); }
    @Override public Redirect followRedirects() { return delegate.followRedirects(); }
    @Override public Optional<ProxySelector> proxy() { return delegate.proxy(); }
    @Override public SSLContext sslContext() { return delegate.sslContext(); }
    @Override public SSLParameters sslParameters() { return delegate.sslParameters(); }
    @Override public Optional<Authenticator> authenticator() { return delegate.authenticator(); }
    @Override public Version version() { return delegate.version(); }
    @Override public Optional<Executor> executor() { return delegate.executor(); }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        throw new UnsupportedOperationException("The Partner API SDK is synchronous; use send()");
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler,
                                                            HttpResponse.PushPromiseHandler<T> push) {
        throw new UnsupportedOperationException("The Partner API SDK is synchronous; use send()");
    }
}
