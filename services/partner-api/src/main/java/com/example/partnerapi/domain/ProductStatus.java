package com.example.partnerapi.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Lifecycle of a product, with its allowed transitions.
 *
 * <pre>
 *   DRAFT ──► ACTIVE ◄──► OUT_OF_STOCK
 *     │         │              │
 *     └─────────┴──────────────┴──► DISCONTINUED   (terminal)
 * </pre>
 *
 * Staying in the same status is always allowed, so a {@code PUT} that does not change the
 * status never fails on this rule.
 */
public enum ProductStatus {
    /** Being prepared; not yet sellable. */
    DRAFT,
    /** Sellable. Requires stock &gt; 0. */
    ACTIVE,
    /** Listed but temporarily unavailable. */
    OUT_OF_STOCK,
    /** Permanently withdrawn. No further transitions. */
    DISCONTINUED;

    /**
     * @param target the requested new status
     * @return {@code true} if moving from this status to {@code target} is allowed
     */
    public boolean canTransitionTo(ProductStatus target) {
        return this == target || allowedTargets().contains(target);
    }

    private Set<ProductStatus> allowedTargets() {
        return switch (this) {
            case DRAFT -> EnumSet.of(ACTIVE, DISCONTINUED);
            case ACTIVE -> EnumSet.of(OUT_OF_STOCK, DISCONTINUED);
            case OUT_OF_STOCK -> EnumSet.of(ACTIVE, DISCONTINUED);
            case DISCONTINUED -> EnumSet.noneOf(ProductStatus.class);
        };
    }
}
