package com.example.partnerapi.web;

import com.example.partnerapi.api.dto.PageResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Applies a {@link SparseFieldset} registered by a controller to the outgoing JSON.
 *
 * <p>For a {@link PageResponse} the selection applies to each element of {@code data};
 * paging metadata and links are left alone. Error bodies are never trimmed.
 */
@RestControllerAdvice
public class SparseFieldsetAdvice implements ResponseBodyAdvice<Object> {

    private final ObjectMapper objectMapper;

    /** @param objectMapper Spring's configured mapper, so the trimmed output keeps our JSON conventions */
    public SparseFieldsetAdvice(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return MappingJackson2HttpMessageConverter.class.isAssignableFrom(converterType);
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body == null || body instanceof ProblemDetail || !(request instanceof ServletServerHttpRequest servlet)) {
            return body;
        }
        Object attr = servlet.getServletRequest().getAttribute(SparseFieldset.REQUEST_ATTRIBUTE);
        if (!(attr instanceof SparseFieldset selection)) {
            return body;
        }
        JsonNode tree = objectMapper.valueToTree(body);
        if (body instanceof PageResponse<?> && tree.get("data") != null) {
            tree.get("data").forEach(item -> retain(item, selection));
        } else {
            retain(tree, selection);
        }
        return tree;
    }

    private static void retain(JsonNode node, SparseFieldset selection) {
        if (node instanceof ObjectNode obj) {
            obj.retain(selection.fields());
        }
    }
}
