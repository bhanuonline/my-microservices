package com.example.partnerapi.service;

import com.example.partnerapi.api.dto.CreateProductRequest;
import com.example.partnerapi.api.dto.ProductResponse;
import com.example.partnerapi.api.dto.ProductSearchParams;
import com.example.partnerapi.api.dto.ReplaceProductRequest;
import com.example.partnerapi.domain.Product;
import com.example.partnerapi.domain.ProductStatus;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.BadRequestException;
import com.example.partnerapi.error.Exceptions.BusinessRuleViolationException;
import com.example.partnerapi.error.Exceptions.ConflictException;
import com.example.partnerapi.error.Exceptions.RequestValidationException;
import com.example.partnerapi.error.Exceptions.ResourceNotFoundException;
import com.example.partnerapi.error.FieldViolation;
import com.example.partnerapi.error.JsonPaths;
import com.example.partnerapi.mapper.ProductMapper;
import com.example.partnerapi.cache.ProductCache;
import com.example.partnerapi.repository.ProductRepository;
import com.example.partnerapi.web.CursorCodec;
import com.example.partnerapi.web.ETags;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.example.partnerapi.repository.ProductSpecifications.categoryIs;
import static com.example.partnerapi.repository.ProductSpecifications.currencyIs;
import static com.example.partnerapi.repository.ProductSpecifications.nameContains;
import static com.example.partnerapi.repository.ProductSpecifications.ownedBy;
import static com.example.partnerapi.repository.ProductSpecifications.priceAtLeast;
import static com.example.partnerapi.repository.ProductSpecifications.priceAtMost;
import static com.example.partnerapi.repository.ProductSpecifications.statusIn;

/**
 * Product use cases. Owns transactions, business rules and optimistic-concurrency checks;
 * knows nothing about HTTP beyond the {@code If-Match} value passed in.
 *
 * <p><b>Ownership:</b> every method takes the calling partner's id (from the validated token,
 * never from client input) and scopes all reads and writes by it. Another partner's product is
 * indistinguishable from a non-existent one: both are 404, so ids cannot be probed.
 *
 * <p><b>Audit:</b> every successful write is logged on the {@code AUDIT} logger with partner,
 * action, product id and resulting version.
 *
 * <p>Business rules enforced here (validation of single fields lives on the DTOs):
 * <ul>
 *   <li>SKU is unique per partner forever, including deleted products ({@code PRD-409-001}).</li>
 *   <li>Status changes must follow {@link ProductStatus#canTransitionTo} ({@code PRD-422-001});
 *       a new product starts as {@code DRAFT} or {@code ACTIVE}.</li>
 *   <li>An {@code ACTIVE} product must have stock ({@code PRD-422-002}).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class ProductService {

    /** API sort field → entity property. Anything else is rejected. */
    static final Map<String, String> SORTABLE = Map.of(
            "name", "name",
            "price", "priceAmount",
            "stockQuantity", "stockQuantity",
            "createdAt", "createdAt",
            "updatedAt", "updatedAt",
            "sku", "sku");

    /** Members a PATCH may not touch; reported as read-only rather than "unknown". */
    private static final Set<String> READ_ONLY = Set.of("id", "sku", "createdAt", "updatedAt");

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    private final ProductRepository repository;
    private final ProductCache cache;
    private final CursorCodec cursors;
    private final ProductMapper mapper;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    /**
     * @param repository   product persistence
     * @param mapper       DTO/entity mapping
     * @param objectMapper used to apply merge patches with the API's JSON rules
     * @param validator    Bean Validation, for patched documents
     * @param cache        read cache for {@link #get}
     * @param cursors      signs keyset cursors ({@link #searchKeyset})
     */
    public ProductService(ProductRepository repository, ProductMapper mapper,
                          ObjectMapper objectMapper, Validator validator, ProductCache cache, CursorCodec cursors) {
        this.cache = cache;
        this.cursors = cursors;
        this.repository = repository;
        this.mapper = mapper;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    /**
     * Filtered, sorted, paged search.
     *
     * @param partnerId calling partner
     * @param params    validated query parameters
     * @return one page of the partner's products
     * @throws BadRequestException on an unknown sort field
     */
    public Page<ProductResponse> search(String partnerId, ProductSearchParams params) {
        Sort sort = SortParser.parse(params.sort(), SORTABLE, Sort.by(Sort.Order.desc("createdAt")), "id");
        Specification<Product> spec = Specification.where(ownedBy(partnerId))
                .and(statusIn(params.status()))
                .and(categoryIs(params.category()))
                .and(nameContains(params.q()))
                .and(currencyIs(params.currency()))
                .and(priceAtLeast(params.minPrice()))
                .and(priceAtMost(params.maxPrice()));
        return repository.findAll(spec, PageRequest.of(params.page(), params.size(), sort))
                .map(mapper::toResponse);
    }

    /**
     * @param partnerId calling partner
     * @param id        public id
     * @return the product and its version
     * @throws ResourceNotFoundException if absent, deleted or owned by another partner
     */
    public Versioned<ProductResponse> get(String partnerId, UUID id) {
        Optional<Versioned<ProductResponse>> cached = cache.get(partnerId, id);
        if (cached.isPresent()) {
            return cached.get();
        }
        Product p = load(partnerId, id);
        Versioned<ProductResponse> result = new Versioned<>(mapper.toResponse(p), p.getVersion());
        cache.put(p.getOwnerId(), result);
        return result;
    }

    /**
     * @param partnerId calling partner, who becomes the owner
     * @param request   validated create request
     * @return the created product
     * @throws ConflictException              if the partner ever used the SKU
     * @throws BusinessRuleViolationException if the initial status/stock combination is illegal
     */
    @Transactional
    public Versioned<ProductResponse> create(String partnerId, CreateProductRequest request) {
        if (request.status() != ProductStatus.DRAFT && request.status() != ProductStatus.ACTIVE) {
            throw new BusinessRuleViolationException(ErrorCode.INVALID_STATUS_TRANSITION,
                    "A new product must start as DRAFT or ACTIVE, not " + request.status());
        }
        requireStockIfActive(request.status(), request.stockQuantity());
        if (repository.countBySkuIncludingDeleted(partnerId, request.sku()) > 0) {
            throw duplicateSku(request.sku());
        }
        try {
            Product product = mapper.toEntity(request);
            product.assignOwner(partnerId);
            Product saved = repository.saveAndFlush(product);
            audit(partnerId, "product.create", saved);
            return new Versioned<>(mapper.toResponse(saved), saved.getVersion());
        } catch (DataIntegrityViolationException race) {
            // Another request inserted the same SKU between our check and our insert.
            throw duplicateSku(request.sku());
        }
    }

    /**
     * Full replacement ({@code PUT}).
     *
     * @param partnerId calling partner
     * @param id        public id
     * @param ifMatch   client's {@code If-Match} header
     * @param request   validated new state
     * @return the updated product with its new version
     */
    @Transactional
    public Versioned<ProductResponse> replace(String partnerId, UUID id, String ifMatch, ReplaceProductRequest request) {
        Product p = load(partnerId, id);
        ETags.requireMatch(ifMatch, p.getVersion());
        return applyReplacement(partnerId, "product.replace", p, request);
    }

    /**
     * Partial update with an RFC 7396 merge patch ({@code PATCH}). The patch is merged into the
     * current state, and the result is validated exactly like a {@code PUT} body.
     *
     * @param partnerId calling partner
     * @param id        public id
     * @param ifMatch   client's {@code If-Match} header
     * @param patch     merge-patch document; must be a JSON object
     * @return the updated product with its new version
     */
    @Transactional
    public Versioned<ProductResponse> patch(String partnerId, UUID id, String ifMatch, JsonNode patch) {
        return patch(partnerId, id, ifMatch, patch, PatchView.identity());
    }

    /**
     * How a version presents the writable state of a product to a merge patch. v1 patches the
     * {@link ReplaceProductRequest} shape directly; v2 patches its own shape (money in minor
     * units) and converts back. The domain operation, the transaction and the ETag check are
     * the same for every version.
     *
     * @param <V> the version's writable representation
     */
    public interface PatchView<V> {

        /** @return the representation class (bound with unknown-member rejection, then validated) */
        Class<V> type();

        /**
         * @param current current state in v1 terms
         * @return the same state in this version's terms
         */
        V toView(ReplaceProductRequest current);

        /**
         * @param merged validated result of the patch in this version's terms
         * @return the new state in v1 terms
         */
        ReplaceProductRequest fromView(V merged);

        /** @return the v1 shape itself */
        static PatchView<ReplaceProductRequest> identity() {
            return new PatchView<>() {
                @Override public Class<ReplaceProductRequest> type() { return ReplaceProductRequest.class; }
                @Override public ReplaceProductRequest toView(ReplaceProductRequest current) { return current; }
                @Override public ReplaceProductRequest fromView(ReplaceProductRequest merged) { return merged; }
            };
        }
    }

    /**
     * Merge-patches a product through a version's representation: one transaction, one row
     * load, one ETag check, so there is no read-then-write race between versions.
     *
     * @param partnerId calling partner
     * @param id        public id
     * @param ifMatch   client's {@code If-Match} header
     * @param patch     merge-patch document in the version's terms; must be a JSON object
     * @param view      the version's representation
     * @param <V>       representation type
     * @return the updated product with its new version
     */
    @Transactional
    public <V> Versioned<ProductResponse> patch(String partnerId, UUID id, String ifMatch, JsonNode patch, PatchView<V> view) {
        if (patch == null || !patch.isObject()) {
            throw new BadRequestException(ErrorCode.MALFORMED_REQUEST, "A merge patch must be a JSON object");
        }
        for (String field : READ_ONLY) {
            if (patch.has(field)) {
                throw new BadRequestException(ErrorCode.READ_ONLY_FIELD, field, "is read-only and cannot be patched");
            }
        }
        Product p = load(partnerId, id);
        ETags.requireMatch(ifMatch, p.getVersion());

        JsonNode current = objectMapper.valueToTree(view.toView(mapper.toReplaceRequest(p)));
        V merged = bind(JsonMergePatch.apply(current, patch), view.type());
        validate(merged);
        ReplaceProductRequest request = view.fromView(merged);
        validate(request);
        return applyReplacement(partnerId, "product.patch", p, request);
    }

    /**
     * Keyset ("seek") search, newest first: the cursor holds the last row's
     * {@code (createdAt, id)}, so every page is one indexed range scan, whatever its depth, and
     * rows inserted meanwhile never shift or duplicate items. No totals.
     *
     * @param partnerId calling partner
     * @param filters   filters (all optional)
     * @param cursor    opaque cursor from the previous page, or null
     * @param limit     page size
     * @return one slice
     */
    public KeysetSlice searchKeyset(String partnerId, KeysetFilters filters, String cursor, int limit) {
        String fingerprint = filters.fingerprint();
        CursorCodec.Position after = cursors.decode(cursor, fingerprint);
        Specification<Product> spec = Specification.where(ownedBy(partnerId))
                .and(statusIn(filters.status()))
                .and(categoryIs(filters.category()))
                .and(nameContains(filters.q()))
                .and(currencyIs(filters.currency()));
        if (after != null) {
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.lessThan(root.get("createdAt"), after.createdAt()),
                    cb.and(cb.equal(root.get("createdAt"), after.createdAt()), cb.lessThan(root.get("publicId"), after.id()))));
        }
        List<Product> rows = repository.findBy(spec, q -> q
                .sortBy(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("publicId")))
                .limit(limit + 1)                                  // one extra row = "is there more?"
                .all());
        boolean hasMore = rows.size() > limit;
        List<Product> page = hasMore ? rows.subList(0, limit) : rows;
        String next = null;
        if (hasMore) {
            Product last = page.get(page.size() - 1);
            next = cursors.encode(new CursorCodec.Position(last.getCreatedAt(), last.getPublicId()), fingerprint);
        }
        return new KeysetSlice(page.stream().map(mapper::toResponse).toList(), hasMore, next);
    }

    /**
     * @param status   statuses, or null/empty for all
     * @param category exact category, or null
     * @param q        name contains, or null
     * @param currency currency, or null
     */
    public record KeysetFilters(List<ProductStatus> status, String category, String q, String currency) {

        /**
         * @return a stable digest of the filters: a cursor is only valid with the filters it was
         *         issued for. Hashed, because cursors are readable (base64) and the search text is
         *         the partner's data; and because the cursor format uses '|' as its separator.
         */
        public String fingerprint() {
            String raw = String.join("\u0000",
                    status == null ? "" : status.stream().map(Enum::name).sorted().distinct().collect(java.util.stream.Collectors.joining(",")),
                    category == null ? "" : category.toUpperCase(java.util.Locale.ROOT),
                    q == null ? "" : q.toLowerCase(java.util.Locale.ROOT),
                    currency == null ? "" : currency);
            try {
                byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                return java.util.HexFormat.of().formatHex(digest, 0, 8);
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /**
     * @param items      products of this slice
     * @param hasMore    whether a next slice exists
     * @param nextCursor cursor for it, or null
     */
    public record KeysetSlice(List<ProductResponse> items, boolean hasMore, String nextCursor) {
    }

    /**
     * Soft delete.
     *
     * @param partnerId calling partner
     * @param id        public id
     * @param ifMatch   client's {@code If-Match} header
     */
    @Transactional
    public void delete(String partnerId, UUID id, String ifMatch) {
        Product p = load(partnerId, id);
        ETags.requireMatch(ifMatch, p.getVersion());
        p.markDeleted();
        audit(partnerId, "product.delete", repository.saveAndFlush(p));
    }

    // ------------------------------------------------------------------ internals

    private Versioned<ProductResponse> applyReplacement(String partnerId, String action, Product p,
                                                        ReplaceProductRequest request) {
        if (!p.getStatus().canTransitionTo(request.status())) {
            throw new BusinessRuleViolationException(ErrorCode.INVALID_STATUS_TRANSITION,
                    "Cannot change status from %s to %s".formatted(p.getStatus(), request.status()));
        }
        requireStockIfActive(request.status(), request.stockQuantity());
        mapper.replace(request, p);
        // Flush now so the @Version increment is visible for the response ETag.
        Product saved = repository.saveAndFlush(p);
        audit(partnerId, action, saved);
        return new Versioned<>(mapper.toResponse(saved), saved.getVersion());
    }

    private static void audit(String partnerId, String action, Product p) {
        audit.info("partner={} action={} product={} version={}", partnerId, action, p.getPublicId(), p.getVersion());
    }

    private static void requireStockIfActive(ProductStatus status, int stock) {
        if (status == ProductStatus.ACTIVE && stock == 0) {
            throw new BusinessRuleViolationException(ErrorCode.ACTIVE_REQUIRES_STOCK,
                    "An ACTIVE product must have stockQuantity > 0; use OUT_OF_STOCK instead");
        }
    }

    private Product load(String partnerId, UUID id) {
        return repository.findByPublicIdAndOwnerId(id, partnerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PRODUCT_NOT_FOUND, "Product", id));
    }

    private <T> T bind(JsonNode merged, Class<T> type) {
        try {
            return objectMapper.treeToValue(merged, type);
        } catch (UnrecognizedPropertyException e) {
            throw new BadRequestException(ErrorCode.UNKNOWN_FIELD, JsonPaths.of(e), "is not a recognised field");
        } catch (MismatchedInputException e) {
            throw new BadRequestException(ErrorCode.MALFORMED_REQUEST, JsonPaths.of(e), "has an invalid value or type");
        } catch (JsonProcessingException e) {
            throw new BadRequestException(ErrorCode.MALFORMED_REQUEST, "The merge patch could not be applied");
        }
    }

    private <T> void validate(T request) {
        Set<ConstraintViolation<T>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            List<FieldViolation> errors = violations.stream()
                    .map(v -> new FieldViolation(v.getPropertyPath().toString(), v.getMessage()))
                    .sorted(Comparator.comparing(FieldViolation::field))
                    .toList();
            throw new RequestValidationException(errors);
        }
    }

    private static ConflictException duplicateSku(String sku) {
        return new ConflictException(ErrorCode.DUPLICATE_SKU,
                "SKU '%s' is already in use by your account (SKUs are never reused, even after deletion)".formatted(sku));
    }
}
