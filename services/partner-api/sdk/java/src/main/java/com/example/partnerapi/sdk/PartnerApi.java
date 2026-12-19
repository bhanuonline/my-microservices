package com.example.partnerapi.sdk;

import com.example.partnerapi.sdk.v1.api.OrdersApi;
import com.example.partnerapi.sdk.v2.api.ProductsApi;

import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/**
 * Entry point of the Partner API Java SDK. Thread-safe; build one per base URL and share it.
 * <pre>{@code
 * PartnerApi sdk = PartnerApi.builder()
 *         .baseUrl("https://api.example.com")
 *         .clientCredentials(URI.create("https://auth.example.com/oauth2/token"), id, secret,
 *                 "products.read products.write orders.read orders.write")
 *         .build();
 *
 * Versioned<Product> p = sdk.products().get(productId);       // v2
 * Versioned<OrderResponse> o = sdk.orders().place(request);   // v1, exactly once
 * }</pre>
 * The facades cover the common flows; for everything else use the generated clients from
 * {@link #v1()} and {@link #v2()}: they share this SDK's auth, retries and request ids.
 */
public final class PartnerApi {

    private static final Logger LOG = Logger.getLogger(PartnerApi.class.getName());

    private final com.example.partnerapi.sdk.v1.client.ApiClient v1;
    private final com.example.partnerapi.sdk.v2.client.ApiClient v2;
    private final Products products;
    private final Orders orders;

    private PartnerApi(Builder b) {
        HttpClient.Builder http = new SdkHttpClientBuilder(b);
        String base = b.baseUrl.replaceAll("/+$", "");
        v1 = new com.example.partnerapi.sdk.v1.client.ApiClient(http, new com.example.partnerapi.sdk.v1.client.ApiClient().getObjectMapper(), base);
        v2 = new com.example.partnerapi.sdk.v2.client.ApiClient(http, new com.example.partnerapi.sdk.v2.client.ApiClient().getObjectMapper(), base);
        v1.setReadTimeout(b.readTimeout);
        v2.setReadTimeout(b.readTimeout);
        products = new Products(new ProductsApi(v2));
        orders = new Orders(new OrdersApi(v1));
    }

    /** @return a builder */
    public static Builder builder() {
        return new Builder();
    }

    /** @return products (API v2) */
    public Products products() {
        return products;
    }

    /** @return orders (API v1) */
    public Orders orders() {
        return orders;
    }

    /** @return generated v1 client: pass to {@code new WebhooksApi(sdk.v1())} etc. */
    public com.example.partnerapi.sdk.v1.client.ApiClient v1() {
        return v1;
    }

    /** @return generated v2 client */
    public com.example.partnerapi.sdk.v2.client.ApiClient v2() {
        return v2;
    }

    /** Configures a {@link PartnerApi}. */
    public static final class Builder {

        private String baseUrl;
        private TokenProvider tokens;
        private RetryPolicy retry = RetryPolicy.DEFAULT;
        private Duration connectTimeout = Duration.ofSeconds(5);
        private Duration readTimeout = Duration.ofSeconds(30);
        private Consumer<DeprecationNotice> onDeprecation = n -> LOG.log(Level.WARNING,
                "Partner API: {0} {1} is deprecated (sunset {2}). Migration: {3}",
                new Object[]{n.method(), n.path(), n.sunset(), n.link()});
        private SdkHttpClient.Sleeper sleeper = d -> Thread.sleep(d.toMillis());

        private Builder() {
        }

        /** @param url API root, e.g. {@code https://api.example.com} @return this */
        public Builder baseUrl(String url) {
            this.baseUrl = url;
            return this;
        }

        /**
         * OAuth2 client credentials, with token caching and refresh.
         *
         * @param tokenUrl     token endpoint
         * @param clientId     client id
         * @param clientSecret client secret
         * @param scope        space-separated scopes, or null
         * @return this
         */
        public Builder clientCredentials(URI tokenUrl, String clientId, String clientSecret, String scope) {
            return tokenProvider(new ClientCredentialsTokenProvider(tokenUrl, clientId, clientSecret, scope));
        }

        /** @param provider custom token source @return this */
        public Builder tokenProvider(TokenProvider provider) {
            this.tokens = provider;
            return this;
        }

        /** @param policy retries; {@link RetryPolicy#NONE} to disable @return this */
        public Builder retry(RetryPolicy policy) {
            this.retry = Objects.requireNonNull(policy);
            return this;
        }

        /** @param t connect timeout @return this */
        public Builder connectTimeout(Duration t) {
            this.connectTimeout = t;
            return this;
        }

        /** @param t per-request timeout @return this */
        public Builder readTimeout(Duration t) {
            this.readTimeout = t;
            return this;
        }

        /** @param listener called once per deprecated endpoint (default: a log warning) @return this */
        public Builder onDeprecation(Consumer<DeprecationNotice> listener) {
            this.onDeprecation = listener;
            return this;
        }

        Builder sleeper(SdkHttpClient.Sleeper s) {
            this.sleeper = s;
            return this;
        }

        /** @return the SDK */
        public PartnerApi build() {
            Objects.requireNonNull(baseUrl, "baseUrl");
            Objects.requireNonNull(tokens, "a token provider (clientCredentials or tokenProvider)");
            return new PartnerApi(this);
        }
    }

    /** Hands the generated clients one shared {@link SdkHttpClient}. */
    private static final class SdkHttpClientBuilder implements HttpClient.Builder {

        private final SdkHttpClient client;

        SdkHttpClientBuilder(Builder b) {
            HttpClient delegate = HttpClient.newBuilder().connectTimeout(b.connectTimeout)
                    .followRedirects(HttpClient.Redirect.NEVER).build();
            client = new SdkHttpClient(delegate, b.tokens, b.retry, b.onDeprecation, b.sleeper);
        }

        @Override public HttpClient build() { return client; }

        private static UnsupportedOperationException fixed() {
            return new UnsupportedOperationException("Configure HTTP through PartnerApi.builder()");
        }

        @Override public HttpClient.Builder cookieHandler(CookieHandler h) { throw fixed(); }
        @Override public HttpClient.Builder connectTimeout(Duration d) { throw fixed(); }
        @Override public HttpClient.Builder sslContext(SSLContext c) { throw fixed(); }
        @Override public HttpClient.Builder sslParameters(SSLParameters p) { throw fixed(); }
        @Override public HttpClient.Builder executor(Executor e) { throw fixed(); }
        @Override public HttpClient.Builder followRedirects(HttpClient.Redirect r) { throw fixed(); }
        @Override public HttpClient.Builder version(HttpClient.Version v) { throw fixed(); }
        @Override public HttpClient.Builder priority(int p) { throw fixed(); }
        @Override public HttpClient.Builder proxy(ProxySelector s) { throw fixed(); }
        @Override public HttpClient.Builder authenticator(Authenticator a) { throw fixed(); }
    }
}
