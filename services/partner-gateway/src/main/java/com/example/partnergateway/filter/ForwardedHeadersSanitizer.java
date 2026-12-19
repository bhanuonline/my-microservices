package com.example.partnergateway.filter;

import com.example.partnergateway.config.GatewaySettings;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Set;

/**
 * We are the edge: {@code Forwarded} / {@code X-Forwarded-*} sent by a client are claims, not
 * facts. partner-api builds its public URLs (Location, pagination links) from these headers and
 * logs the client IP from them, so a forged {@code X-Forwarded-Host} could make it hand out links
 * to an attacker's host. They are removed here, unless the request comes from a configured
 * trusted proxy (a load balancer in front of us); the gateway's routing then adds its own
 * {@code X-Forwarded-For/Proto/Host/Port} from the real connection.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class ForwardedHeadersSanitizer implements WebFilter {

    static final List<String> FORWARDING = List.of("Forwarded", "X-Forwarded-For", "X-Forwarded-Host",
            "X-Forwarded-Proto", "X-Forwarded-Port", "X-Forwarded-Prefix", "X-Real-IP");

    private final Set<String> trusted;

    public ForwardedHeadersSanitizer(GatewaySettings settings) {
        this.trusted = Set.copyOf(settings.trustedProxies());
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        String ip = remote == null || remote.getAddress() == null ? null : remote.getAddress().getHostAddress();
        if (ip != null && trusted.contains(ip)) {
            return chain.filter(exchange);
        }
        HttpHeaders incoming = exchange.getRequest().getHeaders();
        if (FORWARDING.stream().noneMatch(incoming::containsKey)) {
            return chain.filter(exchange);
        }
        return chain.filter(exchange.mutate().request(r -> r.headers(h -> FORWARDING.forEach(h::remove))).build());
    }
}
