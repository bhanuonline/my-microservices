package com.example.partnerapi.api.v2;

import com.example.partnerapi.api.dto.CursorPage;
import com.example.partnerapi.api.v2.dto.CreateProductV2Request;
import com.example.partnerapi.api.v2.dto.ProductSearchV2Params;
import com.example.partnerapi.api.v2.dto.ProductV2;
import com.example.partnerapi.security.CurrentPartner;
import com.example.partnerapi.security.Scopes;
import com.example.partnerapi.service.ProductService;
import com.example.partnerapi.service.Versioned;
import com.example.partnerapi.web.ApiMediaTypes;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

/**
 * Products, v2. Breaking changes from v1 (see {@code docs/migrations/products-v2.md}):
 * <ol>
 *   <li><b>Money in minor units</b>: {@code {"amountMinor":1250,"currency":"INR"}}.</li>
 *   <li><b>Cursor pagination</b>: {@code limit} + {@code cursor}, newest first; no {@code page},
 *       {@code size}, {@code sort} or totals.</li>
 *   <li><b>No {@code PUT}</b>: updates are merge patches only. A full replacement silently
 *       clears members the client doesn't know about yet (members added after its SDK was
 *       generated), which is exactly what "clients ignore unknown members" invites.</li>
 * </ol>
 * Everything else is identical to v1, and both versions work on the same products: same ids,
 * same ETags (a v1 ETag is valid in a v2 {@code If-Match} and vice versa), same errors, scopes,
 * rate limits and cache. There is no second domain model, only {@link ProductsV2}.
 */
@RestController
@Validated
@RequestMapping(path = "/v2/products", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Products", description = "Product catalogue: create, read, update and list products")
public class ProductV2Controller {

    private static final String IF_MATCH_REQUIRED =
            "ETag from a previous GET (e.g. `\"3\"`). Required: missing → 428, stale → 412. ETags are shared with v1.";

    private final ProductService service;

    /** @param service product use cases (shared with v1) */
    public ProductV2Controller(ProductService service) {
        this.service = service;
    }

    /**
     * Lists products, newest first, with cursor pagination.
     *
     * @param params    filters, limit and cursor
     * @param partnerId calling partner
     * @return one page
     */
    @GetMapping
    @Operation(operationId = "listProducts", summary = "List products",
            description = """
                    Newest first. **Cursor pagination**: follow `links.next` (or pass `page.nextCursor` as `cursor`) \
                    until `page.hasMore` is false. Cursors are opaque, signed, and only valid with the filters they \
                    were issued for. No totals, and no gaps or duplicates while products are being created.""")
    @ApiResponse(responseCode = "200", description = "A page of products",
            headers = @Header(name = HttpHeaders.LINK, description = "RFC 8288 `next` link", schema = @Schema(type = "string")))
    @PreAuthorize(Scopes.HAS_PRODUCTS_READ)
    public ResponseEntity<CursorPage<ProductV2>> list(@Valid @ParameterObject ProductSearchV2Params params,
                                                      @CurrentPartner String partnerId) {
        ProductService.KeysetSlice slice = service.searchKeyset(partnerId,
                new ProductService.KeysetFilters(params.status(), params.category(), params.q(), params.currency()),
                params.cursor(), params.limit());
        String self = ServletUriComponentsBuilder.fromCurrentRequest().build().toUriString();
        String next = slice.nextCursor() == null ? null
                : ServletUriComponentsBuilder.fromCurrentRequest().replaceQueryParam("cursor", slice.nextCursor()).build().toUriString();
        CursorPage<ProductV2> body = new CursorPage<>(slice.items().stream().map(ProductsV2::toV2).toList(),
                new CursorPage.Meta(params.limit(), slice.hasMore(), slice.nextCursor()),
                new CursorPage.Links(self, next));
        ResponseEntity.BodyBuilder ok = ResponseEntity.ok().cacheControl(CacheControl.noCache());
        if (next != null) {
            ok.header(HttpHeaders.LINK, "<" + next + ">; rel=\"next\"");
        }
        return ok.body(body);
    }

    /**
     * @param id        product id
     * @param partnerId calling partner
     * @return the product with its ETag
     */
    @GetMapping("/{id}")
    @Operation(operationId = "getProduct", summary = "Get a product",
            description = "Returns the product and its `ETag`. Send `If-None-Match: <etag>` to get `304 Not Modified` when unchanged.",
            parameters = @Parameter(in = ParameterIn.HEADER, name = HttpHeaders.IF_NONE_MATCH,
                    description = "ETag from a previous GET", schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "200", description = "The product",
            headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "304", description = "Not modified since the ETag in If-None-Match", content = @Content)
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @PreAuthorize(Scopes.HAS_PRODUCTS_READ)
    public ResponseEntity<ProductV2> get(
            @Parameter(description = "Product id", example = "0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a01") @PathVariable UUID id,
            @CurrentPartner String partnerId) {
        Versioned<com.example.partnerapi.api.dto.ProductResponse> p = service.get(partnerId, id);
        return ResponseEntity.ok().eTag(p.etag()).cacheControl(CacheControl.noCache().cachePrivate()).body(ProductsV2.toV2(p.body()));
    }

    /**
     * @param body      validated create request
     * @param partnerId calling partner, who will own the product
     * @return 201 with {@code Location} and {@code ETag}
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "createProduct", summary = "Create a product",
            description = "Creates a product. The SKU must never have been used before, even by a deleted product.")
    @ApiResponse(responseCode = "201", description = "Created",
            headers = {
                    @Header(name = HttpHeaders.LOCATION, description = "URL of the new product", schema = @Schema(type = "string", format = "uri")),
                    @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag")})
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/UnsupportedMediaType")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    @PreAuthorize(Scopes.HAS_PRODUCTS_WRITE)
    public ResponseEntity<ProductV2> create(@Valid @RequestBody CreateProductV2Request body, @CurrentPartner String partnerId) {
        Versioned<com.example.partnerapi.api.dto.ProductResponse> created = service.create(partnerId, ProductsV2.toV1(body));
        URI location = ServletUriComponentsBuilder.fromCurrentRequestUri().path("/{id}").buildAndExpand(created.body().id()).toUri();
        return ResponseEntity.created(location).eTag(created.etag()).body(ProductsV2.toV2(created.body()));
    }

    /**
     * @param id        product id
     * @param ifMatch   ETag the client last saw (v1 or v2: they are the same)
     * @param patch     RFC 7396 merge patch in v2 terms
     * @param partnerId calling partner
     * @return the updated product with its new ETag
     */
    @PatchMapping(path = "/{id}", consumes = ApiMediaTypes.MERGE_PATCH_JSON)
    @Operation(operationId = "updateProduct", summary = "Update a product",
            description = """
                    Applies an [RFC 7396 JSON Merge Patch](https://www.rfc-editor.org/rfc/rfc7396): send only the members \
                    to change; `null` clears an optional member. Nested objects merge, so `{"price":{"amountMinor":900}}` \
                    keeps the currency. This is the only way to update a product in v2 (there is no `PUT`). \
                    `Content-Type` must be `application/merge-patch+json`. Requires `If-Match`.""")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
            mediaType = ApiMediaTypes.MERGE_PATCH_JSON,
            schema = @Schema(implementation = com.example.partnerapi.api.v2.dto.ProductPatchV2.class),
            examples = @ExampleObject(name = "reprice", value = "{\"price\": {\"amountMinor\": 119900}}")))
    @ApiResponse(responseCode = "200", description = "Updated",
            headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    @ApiResponse(responseCode = "412", ref = "#/components/responses/PreconditionFailed")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/UnsupportedMediaType")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    @ApiResponse(responseCode = "428", ref = "#/components/responses/PreconditionRequired")
    @PreAuthorize(Scopes.HAS_PRODUCTS_WRITE)
    public ResponseEntity<ProductV2> patch(
            @PathVariable UUID id,
            @Parameter(required = true, description = IF_MATCH_REQUIRED) @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody JsonNode patch,
            @CurrentPartner String partnerId) {
        Versioned<com.example.partnerapi.api.dto.ProductResponse> updated =
                service.patch(partnerId, id, ifMatch, patch, ProductsV2.PATCH_VIEW);
        return ResponseEntity.ok().eTag(updated.etag()).body(ProductsV2.toV2(updated.body()));
    }

    /**
     * @param id        product id
     * @param ifMatch   ETag the client last saw
     * @param partnerId calling partner
     * @return 204 No Content
     */
    @DeleteMapping("/{id}")
    @Operation(operationId = "deleteProduct", summary = "Delete a product",
            description = "Soft delete: the product disappears from the API (both versions), but its SKU can never be reused. Requires `If-Match`.")
    @ApiResponse(responseCode = "204", description = "Deleted")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "412", ref = "#/components/responses/PreconditionFailed")
    @ApiResponse(responseCode = "428", ref = "#/components/responses/PreconditionRequired")
    @PreAuthorize(Scopes.HAS_PRODUCTS_WRITE)
    public ResponseEntity<Void> delete(
            @PathVariable UUID id,
            @Parameter(required = true, description = IF_MATCH_REQUIRED) @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @CurrentPartner String partnerId) {
        service.delete(partnerId, id, ifMatch);
        return ResponseEntity.noContent().build();
    }
}
