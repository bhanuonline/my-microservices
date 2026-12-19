package com.example.partnerapi.repository;

import com.example.partnerapi.domain.Product;
import com.example.partnerapi.domain.ProductStatus;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Locale;

/**
 * Composable JPA {@link Specification}s for product search. Each factory returns {@code null}
 * when its filter is absent; {@link Specification#where} / {@code and} skip {@code null}s, so a
 * search only adds the predicates the client actually asked for.
 *
 * <p>All values go through the Criteria API as bind parameters: no string concatenation into
 * queries, so no injection, including through the {@code LIKE} search where wildcard
 * characters in user input are escaped.
 */
public final class ProductSpecifications {

    private ProductSpecifications() {
    }

    /**
     * Mandatory tenant filter: every search starts from this.
     *
     * @param ownerId calling partner
     * @return predicate {@code owner_id = :ownerId}
     */
    public static Specification<Product> ownedBy(String ownerId) {
        return (root, q, cb) -> cb.equal(root.get("ownerId"), ownerId);
    }

    /** @param statuses accepted statuses; {@code null}/empty = any */
    public static Specification<Product> statusIn(Collection<ProductStatus> statuses) {
        return statuses == null || statuses.isEmpty() ? null
                : (root, q, cb) -> root.get("status").in(statuses);
    }

    /** @param category exact category, case-insensitive; {@code null} = any */
    public static Specification<Product> categoryIs(String category) {
        return category == null ? null
                : (root, q, cb) -> cb.equal(cb.upper(root.get("category")), category.toUpperCase(Locale.ROOT));
    }

    /** @param text substring of the name, case-insensitive; {@code null} = any */
    public static Specification<Product> nameContains(String text) {
        if (text == null) {
            return null;
        }
        String escaped = text.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return (root, q, cb) -> cb.like(cb.lower(root.get("name")), "%" + escaped + "%", '\\');
    }

    /** @param currency ISO 4217 code; {@code null} = any */
    public static Specification<Product> currencyIs(String currency) {
        return currency == null ? null : (root, q, cb) -> cb.equal(root.get("priceCurrency"), currency);
    }

    /** @param min inclusive lower bound on price; {@code null} = unbounded */
    public static Specification<Product> priceAtLeast(BigDecimal min) {
        return min == null ? null : (root, q, cb) -> cb.greaterThanOrEqualTo(root.get("priceAmount"), min);
    }

    /** @param max inclusive upper bound on price; {@code null} = unbounded */
    public static Specification<Product> priceAtMost(BigDecimal max) {
        return max == null ? null : (root, q, cb) -> cb.lessThanOrEqualTo(root.get("priceAmount"), max);
    }
}
