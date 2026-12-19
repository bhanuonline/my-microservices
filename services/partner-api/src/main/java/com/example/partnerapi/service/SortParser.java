package com.example.partnerapi.service;

import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.BadRequestException;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Parses the public {@code sort} syntax ({@code -price,name}) into a Spring Data {@link Sort}.
 *
 * <p>Clients sort by <b>API field names</b>, which are translated through an allow-list to
 * entity properties. Passing client input straight to {@code Sort.by(..)} would let callers
 * sort by any internal column (including ones not exposed) and couple the public contract to
 * the persistence model.
 */
public final class SortParser {

    private SortParser() {
    }

    /**
     * @param raw          client value, may be {@code null}
     * @param allowed      API field name → entity property
     * @param defaultSort  used when {@code raw} is empty
     * @param tieBreaker   entity property appended last so paging is deterministic
     * @return the sort to apply
     * @throws BadRequestException if a field is not in {@code allowed}
     */
    public static Sort parse(String raw, Map<String, String> allowed, Sort defaultSort, String tieBreaker) {
        if (raw == null || raw.isBlank()) {
            return defaultSort.and(Sort.by(tieBreaker));
        }
        List<Sort.Order> orders = new ArrayList<>();
        for (String token : raw.split(",")) {
            boolean desc = token.startsWith("-");
            String field = desc ? token.substring(1) : token;
            String property = allowed.get(field);
            if (property == null) {
                throw new BadRequestException(ErrorCode.INVALID_PARAMETER, "sort",
                        "cannot sort by '%s'; allowed: %s".formatted(field, String.join(", ", allowed.keySet().stream().sorted().toList())));
            }
            orders.add(desc ? Sort.Order.desc(property) : Sort.Order.asc(property));
        }
        return Sort.by(orders).and(Sort.by(tieBreaker));
    }
}
