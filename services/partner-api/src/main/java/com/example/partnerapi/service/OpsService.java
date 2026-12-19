package com.example.partnerapi.service;

import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.ResourceNotFoundException;
import com.example.partnerapi.cache.ProductCache;
import com.example.partnerapi.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Operator use cases behind {@code /internal/**}. Unlike {@link ProductService} these are
 * <b>not</b> partner-scoped: operators work across tenants, which is exactly why they sit
 * behind a separate filter chain and roles.
 */
@Service
@Transactional(readOnly = true)
public class OpsService {

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    private final ProductRepository repository;
    private final ProductCache cache;

    /**
     * @param repository product persistence
     * @param cache      product read cache
     */
    public OpsService(ProductRepository repository, ProductCache cache) {
        this.repository = repository;
        this.cache = cache;
    }

    /**
     * @param productsByPartner live product counts: partner → status → count
     * @param deletedProducts   soft-deleted products across all partners
     */
    public record Stats(Map<String, Map<String, Long>> productsByPartner, long deletedProducts) {
    }

    /** @return cross-partner catalogue statistics */
    public Stats stats() {
        Map<String, Map<String, Long>> byPartner = new TreeMap<>();
        for (Object[] row : repository.countByOwnerAndStatus()) {
            byPartner.computeIfAbsent((String) row[0], k -> new TreeMap<>())
                    .put(row[1].toString(), (Long) row[2]);
        }
        return new Stats(byPartner, repository.countDeleted());
    }

    /**
     * Un-deletes a soft-deleted product.
     *
     * @param operator authenticated operator username, for the audit log
     * @param id       product id
     * @throws ResourceNotFoundException if there is no <i>deleted</i> product with this id
     */
    @Transactional
    public void restore(String operator, UUID id) {
        if (repository.restoreDeleted(id.toString()) == 0) {
            throw new ResourceNotFoundException(ErrorCode.PRODUCT_NOT_FOUND, "Deleted product", id);
        }
        cache.evictAfterCommit(id);      // native update: the entity listener doesn't see it
        audit.info("operator={} action=product.restore product={}", operator, id);
    }
}
