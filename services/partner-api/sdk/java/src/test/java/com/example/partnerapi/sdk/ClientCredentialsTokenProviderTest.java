package com.example.partnerapi.sdk;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClientCredentialsTokenProviderTest {

    StubServer auth;
    Instant now = Instant.parse("2026-12-18T10:00:00Z");
    Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return now; }
    };
    ClientCredentialsTokenProvider provider;

    @BeforeEach
    void start() throws Exception {
        auth = new StubServer();
        provider = new ClientCredentialsTokenProvider(URI.create(auth.url() + "/oauth2/token"), "acme client", "s3cr:t",
                "products.read orders.write", HttpClient.newHttpClient(), clock);
    }

    @AfterEach
    void stop() {
        auth.close();
    }

    @Test
    void fetchesWithClientSecretBasicAndCachesUntilShortlyBeforeExpiry() {
        auth.reply(200, "{\"access_token\":\"A\",\"token_type\":\"Bearer\",\"expires_in\":300}")
            .reply(200, "{\"access_token\":\"B\",\"expires_in\":300}");

        assertThat(provider.token()).isEqualTo("A");
        now = now.plusSeconds(269);
        assertThat(provider.token()).isEqualTo("A");             // still cached
        now = now.plusSeconds(1);                                // 30 s before expiry
        assertThat(provider.token()).isEqualTo("B");

        var r = auth.requests.get(0);
        assertThat(r.method()).isEqualTo("POST");
        assertThat(r.body()).isEqualTo("grant_type=client_credentials&scope=products.read+orders.write");
        String basic = new String(Base64.getDecoder().decode(r.header("Authorization").substring(6)), StandardCharsets.UTF_8);
        assertThat(basic).isEqualTo("acme+client:s3cr%3At");    // RFC 6749 §2.3.1 form-encoding
        assertThat(auth.requests).hasSize(2);
    }

    @Test
    void invalidateForcesARefetch() {
        auth.reply(200, "{\"access_token\":\"A\",\"expires_in\":300}").reply(200, "{\"access_token\":\"B\",\"expires_in\":300}");
        provider.token();
        provider.invalidate();
        assertThat(provider.token()).isEqualTo("B");
    }

    @Test
    void aRejectedTokenRequestIsReported() {
        auth.reply(401, "{\"error\":\"invalid_client\"}");
        assertThatThrownBy(provider::token).isInstanceOf(PartnerApiException.class).hasMessageContaining("401").hasMessageContaining("invalid_client");
    }

    @Test
    void tokensWithoutExpiryAreKeptFiveMinutes() {
        auth.reply(200, "{\"access_token\":\"A\"}");
        provider.token();
        now = now.plus(Duration.ofSeconds(269));
        assertThat(provider.token()).isEqualTo("A");
    }
}
