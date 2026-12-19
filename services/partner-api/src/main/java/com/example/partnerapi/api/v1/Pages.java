package com.example.partnerapi.api.v1;

import com.example.partnerapi.api.dto.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the {@link PageResponse} envelope and the matching RFC 8288 {@code Link} header from a
 * Spring Data {@link Page}.
 *
 * <p>Links are derived from the <i>current request URL</i>, so every filter, sort and
 * {@code fields} parameter the client sent is preserved and only {@code page} changes. With
 * {@code server.forward-headers-strategy=framework} the host/scheme are the public ones the
 * gateway received, not the internal pod address.
 */
final class Pages {

    private Pages() {
    }

    /**
     * @param page Spring Data page
     * @param <T>  item type
     * @return envelope with data, metadata and navigation links
     */
    static <T> PageResponse<T> toResponse(Page<T> page) {
        int last = Math.max(page.getTotalPages() - 1, 0);
        int n = page.getNumber();
        PageResponse.PageLinks links = new PageResponse.PageLinks(
                link(n),
                link(0),
                page.hasPrevious() ? link(Math.min(n - 1, last)) : null,
                page.hasNext() ? link(n + 1) : null,
                link(last));
        return new PageResponse<>(page.getContent(),
                new PageResponse.PageMetadata(n, page.getSize(), page.getTotalElements(), page.getTotalPages()),
                links);
    }

    /**
     * @param links page links from {@link #toResponse}
     * @return value for the {@code Link} header, e.g. {@code <...?page=1>; rel="next", ...}
     */
    static String linkHeader(PageResponse.PageLinks links) {
        List<String> parts = new ArrayList<>();
        add(parts, links.first(), "first");
        add(parts, links.prev(), "prev");
        add(parts, links.next(), "next");
        add(parts, links.last(), "last");
        return String.join(", ", parts);
    }

    private static void add(List<String> parts, String url, String rel) {
        if (url != null) {
            parts.add("<" + url + ">; rel=\"" + rel + "\"");
        }
    }

    private static String link(int page) {
        return ServletUriComponentsBuilder.fromCurrentRequest()
                .replaceQueryParam("page", page)
                .build()
                .toUriString();
    }
}
