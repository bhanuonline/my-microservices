package com.example.partnerapi.support;

import com.github.fppt.jedismock.RedisServer;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * An in-process Redis (jedis-mock: real socket, RESP protocol, Lua) with a clock tests can move,
 * so Redis {@code TIME} — which the rate-limit script uses — is deterministic.
 */
public final class RedisTestServer {

    /** A clock tests can advance. */
    public static final class MutableClock extends Clock {
        private volatile Instant now = Instant.parse("2026-12-18T10:00:00Z");

        /** @param instant the new time */
        public void set(Instant instant) {
            now = instant;
        }

        /** @param d how far to move */
        public void advance(Duration d) {
            now = now.plus(d);
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final MutableClock clock = new MutableClock();
    private RedisServer server;
    private int port;

    /** @return this, started on a free port */
    public RedisTestServer start() {
        return startOn(0);
    }

    private RedisTestServer startOn(int requested) {
        try {
            server = RedisServer.newRedisServer(requested).setClock(clock).start();
            port = server.getBindPort();
            return this;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Simulates an outage. */
    public void stop() {
        try {
            server.stop();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** @return whether the server is up */
    public boolean isRunning() {
        return server != null && server.isRunning();
    }

    /** Back on the same port, with empty data (like a restarted Redis without persistence). */
    public void restart() {
        startOn(port);
    }

    /** @return the port */
    public int port() {
        return port;
    }

    /** @return the clock Redis uses for TIME and expiry */
    public MutableClock clock() {
        return clock;
    }

    /** @return a template with a short timeout, like production */
    public StringRedisTemplate template() {
        LettuceConnectionFactory f = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", port),
                LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(500)).build());
        f.afterPropertiesSet();
        f.start();
        return new StringRedisTemplate(f);
    }
}
