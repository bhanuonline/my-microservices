package com.example.partnerapi.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Envelope for every collection response.
 *
 * <pre>{@code
 * { "data": [ ... ],
 *   "page":  { "number": 0, "size": 20, "totalElements": 57, "totalPages": 3 },
 *   "links": { "self": "...", "first": "...", "next": "...", "last": "..." } }
 * }</pre>
 *
 * <p>Collections are always wrapped (never a bare JSON array) so metadata can be added later
 * without a breaking change.
 *
 * @param data  items of the current page
 * @param page  paging metadata
 * @param links navigation links; absent members mean "no such page"
 * @param <T>   item type
 */
@Schema(description = "A page of results")
public record PageResponse<T>(List<T> data, PageMetadata page, PageLinks links) {

    /**
     * @param number        zero-based page index
     * @param size          requested page size
     * @param totalElements matches across all pages
     * @param totalPages    number of pages at this size
     */
    @Schema(description = "Paging metadata")
    public record PageMetadata(
            @Schema(example = "0") int number,
            @Schema(example = "20") int size,
            @Schema(example = "57") long totalElements,
            @Schema(example = "3") int totalPages) {
    }

    /**
     * Absolute URLs that preserve every filter/sort parameter of the original request.
     *
     * @param self  this page
     * @param first first page
     * @param prev  previous page, if any
     * @param next  next page, if any
     * @param last  last page
     */
    @Schema(description = "Pagination links")
    public record PageLinks(String self, String first, String prev, String next, String last) {
    }
}
