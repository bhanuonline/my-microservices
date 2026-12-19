package com.example.partnergateway.filter;

import com.example.partnergateway.config.GatewaySettings;
import com.example.partnergateway.error.EdgeError;
import com.example.partnergateway.error.Problems;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;

import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;

/**
 * Two layers of flood protection at the edge:
 * <ol>
 *   <li><b>per client IP, before authentication</b>: a flood of requests with garbage tokens is
 *       stopped before we spend CPU verifying signatures;</li>
 *   <li><b>per partner, after authentication</b>: one partner's runaway job can't monopolise the
 *       gateway (whatever IPs it comes from).</li>
 * </ol>
 * Both answer {@code 429 GEN-429-001} with {@code Retry-After}, like partner-api's plan limits.
 * Spring Security's WebFilter runs at order -100, hence -200 and -90.
 */
@Configuration
public class EdgeRateLimits {

    /** Clock (replaced in tests). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    @Order(-200)
    WebFilter ipRateLimit(GatewaySettings settings, Problems problems, Clock clock) {
        TokenBuckets buckets = new TokenBuckets(settings.ipLimit(), clock);
        return (exchange, chain) -> {
            Duration wait = buckets.take("ip:" + clientIp(exchange));
            return wait.isZero() ? chain.filter(exchange)
                    : problems.write(exchange, EdgeError.RATE_LIMITED, "Too many requests from this address", wait);
        };
    }

    @Bean
    @Order(-90)
    WebFilter partnerRateLimit(GatewaySettings settings, Problems problems, Clock clock) {
        TokenBuckets buckets = new TokenBuckets(settings.partnerLimit(), clock);
        return (exchange, chain) -> exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .map(p -> partner((JwtAuthenticationToken) p))
                .map(partner -> buckets.take("partner:" + partner))
                .defaultIfEmpty(Duration.ZERO)
                .flatMap(wait -> wait.isZero() ? chain.filter(exchange)
                        : problems.write(exchange, EdgeError.RATE_LIMITED, "Too many requests for this partner", wait));
    }

    static String partner(JwtAuthenticationToken token) {
        String clientId = token.getToken().getClaimAsString("client_id");
        return clientId != null ? clientId : token.getName();
    }

    /** The connection's address. (Behind a trusted proxy, its X-Forwarded-For would be used instead.) */
    static String clientIp(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        return remote == null || remote.getAddress() == null ? "unknown" : remote.getAddress().getHostAddress();
    }
}
