package com.example.partnerapi.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Envelope for cursor-paginated collections.
 *
 * <pre>{@code
 * { "data": [ ... ],
 *   "page":  { "limit": 20, "hasMore": true, "nextCursor": "eyJ..." },
 *   "links": { "self": "...", "next": "...?cursor=eyJ..." } }
 * }</pre>
 *
 * <p>Compared with {@link PageResponse} (offset paging) there are no totals or page numbers:
 * counting every match is the expensive part of offset paging on large, growing tables, and
 * "page 7" is unstable while new rows arrive. Clients simply follow {@code next} until
 * {@code hasMore} is false.
 *
 * @param data  items
 * @param page  cursor metadata
 * @param links {@code self} and, when more data exists, {@code next}
 * @param <T>   item type
 */
@Schema(description = "A cursor-paginated slice of results")
public record CursorPage<T>(List<T> data, Meta page, Links links) {

    /**
     * @param limit      requested page size
     * @param hasMore    whether {@code next} leads to more data
     * @param nextCursor opaque token for the next page; absent on the last page
     */
    @Schema(name = "CursorMeta")
    public record Meta(@Schema(example = "20") int limit, boolean hasMore, String nextCursor) {
    }

    /**
     * @param self this request
     * @param next the next page, absent on the last page
     */
    @Schema(name = "CursorLinks")
    public record Links(String self, String next) {
    }
}
