package com.example.partnerapi.api.v1;

import com.example.partnerapi.api.dto.CreateProductRequest;
import com.example.partnerapi.api.dto.PageResponse;
import com.example.partnerapi.api.dto.ProductResponse;
import com.example.partnerapi.api.dto.ProductSearchParams;
import com.example.partnerapi.api.dto.ReplaceProductRequest;
import com.example.partnerapi.security.CurrentPartner;
import com.example.partnerapi.web.ApiDeprecated;
import com.example.partnerapi.security.Scopes;
import com.example.partnerapi.service.ProductService;
import com.example.partnerapi.service.Versioned;
import com.example.partnerapi.web.ApiMediaTypes;
import com.example.partnerapi.web.SparseFieldset;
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
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

/**
 * {@code /v1/products} – the product catalogue as seen by partners.
 *
 * <p><b>Security:</b> every method declares its scope with {@code @PreAuthorize}
 * ({@code products.read} / {@code products.write}) and receives the caller's partner id via
 * {@link CurrentPartner}; the service scopes all data access by it.
 *
 * <p>Controllers are deliberately thin: bind and validate input, call the service, shape the
 * HTTP response (status, {@code Location}, {@code ETag}, caching headers). No business logic
 * and no entity types appear here.
 *
 * <table>
 *   <caption>Endpoints</caption>
 *   <tr><th>Method</th><th>Path</th><th>Success</th><th>Notes</th></tr>
 *   <tr><td>GET</td><td>/v1/products</td><td>200</td><td>filter, sort, page, sparse fields</td></tr>
 *   <tr><td>GET</td><td>/v1/products/{id}</td><td>200 / 304</td><td>ETag + If-None-Match</td></tr>
 *   <tr><td>POST</td><td>/v1/products</td><td>201</td><td>Location + ETag</td></tr>
 *   <tr><td>PUT</td><td>/v1/products/{id}</td><td>200</td><td>If-Match required</td></tr>
 *   <tr><td>PATCH</td><td>/v1/products/{id}</td><td>200</td><td>merge-patch+json, If-Match required</td></tr>
 *   <tr><td>DELETE</td><td>/v1/products/{id}</td><td>204</td><td>soft delete, If-Match required</td></tr>
 * </table>
 */
@RestController
@RequestMapping(path = "/v1/products", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Products", description = "Product catalogue: create, read, update and search products")
@ApiDeprecated(since = ProductController.DEPRECATED_SINCE, sunset = ProductController.SUNSET, link = ProductController.MIGRATION)
public class ProductController {

    /** v2 products were released, and v1 products deprecated, on this date. */
    static final String DEPRECATED_SINCE = "2026-12-18";
    /** Policy: at least 6 months after {@link #DEPRECATED_SINCE}. */
    static final String SUNSET = "2027-06-30";
    /** Migration guide. */
    static final String MIGRATION = "https://developer.example.com/migrations/products-v2";

    /**
     * Documented as required: missing → 428 problem. The binding itself stays optional so the
     * service answers with that problem rather than Spring's generic 400.
     */
    private static final String IF_MATCH_REQUIRED =
            "ETag from a previous GET (e.g. `\"3\"`). Required: missing → 428, stale → 412. "
                    + "`*` skips the check (not recommended).";

    private final ProductService service;

    /** @param service product use cases */
    public ProductController(ProductService service) {
        this.service = service;
    }

    /**
     * Searches products.
     *
     * @param params    filters, sort, paging and sparse fieldset
     * @param partnerId calling partner (from the token)
     * @param request   current request (for sparse fieldsets)
     * @return one page of products, with navigation links in the body and the {@code Link} header
     */
    @GetMapping
    @Operation(operationId = "searchProducts", summary = "Search products",
            description = """
                    Returns a page of products matching all given filters.

                    * **Paging** – `page` (0-based) and `size` (max 100). Navigation URLs are in `links` and in the `Link` header.
                    * **Sorting** – `sort=-price,name`. Allowed: `name, price, stockQuantity, createdAt, updatedAt, sku`.
                    * **Sparse fields** – `fields=id,name,price` trims every item.
                    """)
    @ApiResponse(responseCode = "200", description = "A page of products",
            headers = @Header(name = HttpHeaders.LINK, description = "RFC 8288 pagination links", schema = @Schema(type = "string")))
    @PreAuthorize(Scopes.HAS_PRODUCTS_READ)
    public ResponseEntity<PageResponse<ProductResponse>> search(@Valid @ParameterObject ProductSearchParams params,
                                                                @CurrentPartner String partnerId,
                                                                HttpServletRequest request) {
        SparseFieldset.apply(params.fields(), ProductResponse.class, request);
        PageResponse<ProductResponse> body = Pages.toResponse(service.search(partnerId, params));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache())
                .header(HttpHeaders.LINK, Pages.linkHeader(body.links()))
                .body(body);
    }

    /**
     * Reads one product. Sends {@code 304 Not Modified} (no body) when {@code If-None-Match}
     * carries the current ETag: Spring MVC evaluates this automatically for a 200 response
     * with an ETag.
     *
     * @param id        product id
     * @param fields    optional sparse fieldset
     * @param partnerId calling partner
     * @param request   current request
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
    public ResponseEntity<ProductResponse> get(
            @Parameter(description = "Product id", example = "0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a01") @PathVariable UUID id,
            @Parameter(description = "Sparse fieldset", example = "id,name,price")
            @RequestParam(required = false) @Size(max = 300) String fields,
            @CurrentPartner String partnerId,
            HttpServletRequest request) {
        SparseFieldset.apply(fields, ProductResponse.class, request);
        Versioned<ProductResponse> product = service.get(partnerId, id);
        return ResponseEntity.ok()
                .eTag(product.etag())
                .cacheControl(CacheControl.noCache().cachePrivate())   // may be stored, must revalidate
                .body(product.body());
    }

    /**
     * Creates a product.
     *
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
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductRequest body,
                                                  @CurrentPartner String partnerId) {
        Versioned<ProductResponse> created = service.create(partnerId, body);
        URI location = ServletUriComponentsBuilder.fromCurrentRequestUri()
                .path("/{id}")
                .buildAndExpand(created.body().id())
                .toUri();
        return ResponseEntity.created(location).eTag(created.etag()).body(created.body());
    }

    /**
     * Replaces a product's mutable state.
     *
     * @param id      product id
     * @param ifMatch ETag the client last saw
     * @param body      complete new state
     * @param partnerId calling partner
     * @return the updated product with its new ETag
     */
    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "replaceProduct", summary = "Replace a product",
            description = "Full replacement: every required member must be sent; omitted optional members are cleared. "
                    + "`sku` is immutable. Requires `If-Match`.")
    @ApiResponse(responseCode = "200", description = "Updated",
            headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    @ApiResponse(responseCode = "412", ref = "#/components/responses/PreconditionFailed")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/UnsupportedMediaType")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    @ApiResponse(responseCode = "428", ref = "#/components/responses/PreconditionRequired")
    @PreAuthorize(Scopes.HAS_PRODUCTS_WRITE)
    public ResponseEntity<ProductResponse> replace(
            @PathVariable UUID id,
            @Parameter(required = true, description = IF_MATCH_REQUIRED) @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ReplaceProductRequest body,
            @CurrentPartner String partnerId) {
        Versioned<ProductResponse> updated = service.replace(partnerId, id, ifMatch, body);
        return ResponseEntity.ok().eTag(updated.etag()).body(updated.body());
    }

    /**
     * Partially updates a product with a JSON Merge Patch.
     *
     * @param id      product id
     * @param ifMatch ETag the client last saw
     * @param patch     RFC 7396 merge patch
     * @param partnerId calling partner
     * @return the updated product with its new ETag
     */
    @PatchMapping(path = "/{id}", consumes = ApiMediaTypes.MERGE_PATCH_JSON)
    @Operation(operationId = "updateProduct", summary = "Update part of a product",
            description = """
                    Applies an [RFC 7396 JSON Merge Patch](https://www.rfc-editor.org/rfc/rfc7396). Send only the members to change; \
                    `null` clears an optional member. Nested objects merge, so `{"price":{"amount":"10.00"}}` keeps the currency. \
                    `Content-Type` must be `application/merge-patch+json`. Requires `If-Match`.""")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
            mediaType = ApiMediaTypes.MERGE_PATCH_JSON,
            schema = @Schema(implementation = com.example.partnerapi.api.dto.ProductPatch.class),
            examples = @ExampleObject(name = "restock", value = "{\"stockQuantity\": 40, \"status\": \"ACTIVE\"}")))
    @ApiResponse(responseCode = "200", description = "Updated",
            headers = @Header(name = HttpHeaders.ETAG, ref = "#/components/headers/ETag"))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflict")
    @ApiResponse(responseCode = "412", ref = "#/components/responses/PreconditionFailed")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/UnsupportedMediaType")
    @ApiResponse(responseCode = "422", ref = "#/components/responses/UnprocessableEntity")
    @ApiResponse(responseCode = "428", ref = "#/components/responses/PreconditionRequired")
    @PreAuthorize(Scopes.HAS_PRODUCTS_WRITE)
    public ResponseEntity<ProductResponse> patch(
            @PathVariable UUID id,
            @Parameter(required = true, description = IF_MATCH_REQUIRED) @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody JsonNode patch,
            @CurrentPartner String partnerId) {
        Versioned<ProductResponse> updated = service.patch(partnerId, id, ifMatch, patch);
        return ResponseEntity.ok().eTag(updated.etag()).body(updated.body());
    }

    /**
     * Soft-deletes a product. Its SKU stays reserved.
     *
     * @param id      product id
     * @param ifMatch   ETag the client last saw
     * @param partnerId calling partner
     * @return 204 No Content
     */
    @DeleteMapping("/{id}")
    @Operation(operationId = "deleteProduct", summary = "Delete a product",
            description = "Soft delete: the product disappears from the API, but its SKU can never be reused. Requires `If-Match`.")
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
