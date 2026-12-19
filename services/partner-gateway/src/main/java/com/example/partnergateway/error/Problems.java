package com.example.partnergateway.error;

import com.example.partnergateway.config.GatewaySettings;
import com.example.partnergateway.filter.RequestIdFilter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes RFC 9457 problems in the same shape as partner-api's: {@code type}, {@code title},
 * {@code status}, {@code detail}, {@code instance}, {@code errorCode}, {@code traceId}
 * (= the request id), so partners and SDKs handle edge and backend errors identically.
 */
@Component
public class Problems {

    private final ObjectMapper json;
    private final String typeBase;

    public Problems(ObjectMapper json, GatewaySettings settings) {
        this.json = json;
        this.typeBase = settings.problemBaseUri();
    }

    /**
     * @param exchange   current exchange
     * @param error      which problem
     * @param detail     explanation for this occurrence
     * @param retryAfter value for {@code Retry-After}, or null
     * @return completion
     */
    public Mono<Void> write(ServerWebExchange exchange, EdgeError error, String detail, Duration retryAfter) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        String requestId = RequestIdFilter.requestId(exchange);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", typeBase + error.slug());
        body.put("title", error.title());
        body.put("status", error.status().value());
        body.put("detail", detail);
        body.put("instance", exchange.getRequest().getPath().value());
        body.put("errorCode", error.code());
        body.put("traceId", requestId);
        byte[] bytes;
        try {
            bytes = json.writeValueAsBytes(body);
        } catch (JsonProcessingException e) {
            bytes = ("{\"status\":" + error.status().value() + ",\"errorCode\":\"" + error.code() + "\"}").getBytes(StandardCharsets.UTF_8);
        }
        response.setStatusCode(error.status());
        HttpHeaders h = response.getHeaders();
        h.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        h.setContentLength(bytes.length);
        h.setCacheControl("no-store");
        if (requestId != null) {
            h.set(RequestIdFilter.HEADER, requestId);
        }
        if (retryAfter != null) {
            h.set(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, retryAfter.toSeconds())));
        }
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }
}
