package com.example.partnerapi.repository;

import com.example.partnerapi.domain.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Data access for {@link Product}. Soft-deleted rows are invisible to every derived and
 * JPQL query (see the entity's {@code @SQLRestriction}); only the native query below sees them.
 */
public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    /**
     * Ownership-scoped lookup. There is deliberately no unscoped {@code findByPublicId}: a
     * partner-facing code path cannot load another partner's product even by mistake.
     *
     * @param publicId the client-facing id
     * @param ownerId  the calling partner
     * @return the live (not deleted) product if it exists <b>and</b> belongs to the partner
     */
    Optional<Product> findByPublicIdAndOwnerId(UUID publicId, String ownerId);

    /**
     * Counts the partner's rows with the given SKU <b>including soft-deleted ones</b>, because a
     * SKU is never reused (the unique constraint spans deleted rows as well).
     *
     * @param ownerId partner
     * @param sku     stock-keeping unit
     * @return number of rows (0 or 1)
     */
    @Query(value = "select count(*) from product where owner_id = :ownerId and sku = :sku", nativeQuery = true)
    long countBySkuIncludingDeleted(@Param("ownerId") String ownerId, @Param("sku") String sku);

    /**
     * Loads and <b>row-locks</b> ({@code SELECT ... FOR UPDATE}) the partner's products for an
     * order, so concurrent orders for the same product serialise instead of overselling.
     *
     * <p>Rows are locked in primary-key order: two orders touching products {A, B} and {B, A}
     * both lock A first, so they cannot deadlock. The lock wait is capped (3 s); on timeout
     * the client gets a retryable 409.
     *
     * @param ownerId    calling partner
     * @param publicIds  products on the order
     * @return the live products found (missing / foreign ids are simply absent)
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query("select p from Product p where p.ownerId = :ownerId and p.publicId in :ids order by p.id")
    List<Product> lockForOrder(@Param("ownerId") String ownerId, @Param("ids") Collection<UUID> publicIds);

    /**
     * Operator statistics: live products per partner and status.
     *
     * @return rows of {@code [ownerId, status, count]}
     */
    @Query("select p.ownerId, p.status, count(p) from Product p group by p.ownerId, p.status order by p.ownerId, p.status")
    List<Object[]> countByOwnerAndStatus();

    /** @return number of soft-deleted products (bypasses the entity's deleted filter) */
    @Query(value = "select count(*) from product where deleted = true", nativeQuery = true)
    long countDeleted();

    /**
     * Operator action: un-delete a product. Bumps the version so cached ETags become stale.
     *
     * @param publicId product id
     * @return rows updated: 1 if a deleted product was restored, 0 otherwise
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update product set deleted = false, version = version + 1, updated_at = CURRENT_TIMESTAMP(6) "
            + "where public_id = :publicId and deleted = true", nativeQuery = true)
    int restoreDeleted(@Param("publicId") String publicId);
}
