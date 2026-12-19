package com.example.partnerapi.web;

import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.BadRequestException;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Parsed value of the {@code fields} query parameter ("sparse fieldsets"), letting clients ask
 * for only the members they need: {@code GET /v1/products?fields=id,name,price}.
 *
 * <p>Controllers call {@link #apply} to validate the parameter against the response type and
 * stash the selection on the request; {@link SparseFieldsetAdvice} trims the JSON just before
 * it is written. Keeping the trimming outside the controller means controllers keep returning
 * typed DTOs, so the OpenAPI schema stays accurate.
 *
 * <p>Only top-level members can be selected. {@code id} is always included so that clients can
 * still address each item.
 *
 * @param fields selected top-level JSON member names
 */
public record SparseFieldset(Set<String> fields) {

    static final String REQUEST_ATTRIBUTE = SparseFieldset.class.getName();

    /**
     * Validates {@code raw} against the record components of {@code type} and, if present,
     * registers the selection for the current request.
     *
     * @param raw     the raw {@code fields} parameter; {@code null}/blank means "everything"
     * @param type    response record whose top-level components may be selected
     * @param request current request, where the selection is stored
     * @throws BadRequestException (400) if an unknown member is requested
     */
    public static void apply(String raw, Class<? extends Record> type, HttpServletRequest request) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        Set<String> allowed = Arrays.stream(type.getRecordComponents())
                .map(rc -> rc.getName())
                .collect(Collectors.toSet());
        Set<String> selected = new LinkedHashSet<>();
        selected.add("id");
        for (String f : raw.split(",")) {
            String name = f.trim();
            if (!allowed.contains(name)) {
                throw new BadRequestException(ErrorCode.INVALID_PARAMETER, "fields",
                        "contains unknown member '%s'; allowed: %s".formatted(
                                name.length() > 40 ? name.substring(0, 40) + "…" : name,
                                String.join(",", allowed.stream().sorted().toList())));
            }
            selected.add(name);
        }
        request.setAttribute(REQUEST_ATTRIBUTE, new SparseFieldset(Set.copyOf(selected)));
    }
}
