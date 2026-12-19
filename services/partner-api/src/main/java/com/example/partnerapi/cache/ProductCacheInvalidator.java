package com.example.partnerapi.cache;

import com.example.partnerapi.domain.Product;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PostUpdate;
import org.springframework.stereotype.Component;

/**
 * JPA entity listener on {@link Product}: any update or delete through JPA, from any service
 * (product API, order stock changes, imports), invalidates the cache after commit. Hibernate
 * gets this bean from Spring, so it is injected like any other.
 */
@Component
public class ProductCacheInvalidator {

    private final ProductCache cache;

    /** @param cache the cache */
    public ProductCacheInvalidator(ProductCache cache) {
        this.cache = cache;
    }

    /**
     * @param product the row just written; its version is already the new one
     */
    @PostUpdate
    @PostRemove
    void changed(Product product) {
        cache.invalidateAfterCommit(product.getPublicId(), product.getVersion());
    }
}
