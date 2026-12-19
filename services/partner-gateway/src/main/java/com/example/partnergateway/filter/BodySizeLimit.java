package com.example.partnergateway.filter;

import com.example.partnergateway.config.GatewaySettings;
import com.example.partnergateway.error.EdgeError;
import com.example.partnergateway.error.Problems;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Refuses a request whose declared {@code Content-Length} exceeds the route's limit with
 * {@code 413 GEN-413-001}, before authentication and before a single body byte is forwarded.
 * Uploads (product imports) get a larger limit. Bodies without a length (chunked) are left to
 * partner-api, which caps what it reads (OWASP API4, Phase 6).
 */
@Component
@Order(-150)
public class BodySizeLimit implements WebFilter {

    static final String UPLOAD_PATH = "/v1/products/imports";

    private final Problems problems;
    private final long max;
    private final long upload;

    public BodySizeLimit(GatewaySettings settings, Problems problems) {
        this.problems = problems;
        this.max = settings.body().max().toBytes();
        this.upload = settings.body().upload().toBytes();
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        long length = exchange.getRequest().getHeaders().getContentLength();
        if (length <= max) {
            return chain.filter(exchange);
        }
        boolean isUpload = HttpMethod.POST.equals(exchange.getRequest().getMethod())
                && UPLOAD_PATH.equals(exchange.getRequest().getPath().value());
        long limit = isUpload ? upload : max;
        return length <= limit ? chain.filter(exchange)
                : problems.write(exchange, EdgeError.PAYLOAD_TOO_LARGE,
                        "Request body of %d bytes exceeds the limit of %d bytes".formatted(length, limit), null);
    }
}
