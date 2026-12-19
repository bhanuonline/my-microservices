package com.example.partnerapi.repository;

import com.example.partnerapi.domain.Order;
import com.example.partnerapi.domain.OrderStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Data access for {@link Order}. Every query is scoped by {@code ownerId}.
 */
public interface OrderRepository extends JpaRepository<Order, Long> {

    /**
     * @param publicId order id
     * @param ownerId  calling partner
     * @return the order with its lines, if it belongs to the partner
     */
    @EntityGraph(attributePaths = "items")
    Optional<Order> findByPublicIdAndOwnerId(UUID publicId, String ownerId);

    /**
     * @param ownerId     calling partner
     * @param statuses    allowed statuses
     * @param createdFrom inclusive lower bound
     * @param createdTo   exclusive upper bound
     * @return matching orders (used for job progress totals)
     */
    @Query("""
            select count(o) from Order o
             where o.ownerId = :ownerId and o.status in :statuses
               and o.createdAt >= :createdFrom and o.createdAt < :createdTo""")
    long countFiltered(@Param("ownerId") String ownerId,
                       @Param("statuses") Collection<OrderStatus> statuses,
                       @Param("createdFrom") Instant createdFrom,
                       @Param("createdTo") Instant createdTo);

    /**
     * One page of a <b>keyset</b> (seek) pagination, newest first.
     *
     * <p>Instead of {@code OFFSET n} (which re-reads and discards n rows, and shifts when new
     * orders arrive), we continue strictly after the last row seen, ordered by
     * {@code (createdAt, publicId)}: {@code publicId} breaks ties between orders created in the same
     * microsecond. Each page is an index range scan on {@code ix_order_owner_created},
     * regardless of depth.
     *
     * @param ownerId       calling partner
     * @param statuses      allowed statuses (all when no filter)
     * @param createdFrom   inclusive lower bound
     * @param createdTo     exclusive upper bound
     * @param afterCreated  cursor position: createdAt of the last row of the previous page, or {@code null}
     * @param afterId       cursor position: publicId of that row, or {@code null}
     * @param limit         page size + 1 (the extra row only tells whether another page exists)
     * @return up to {@code limit} orders
     */
    @Query("""
            select o from Order o
             where o.ownerId = :ownerId
               and o.status in :statuses
               and o.createdAt >= :createdFrom and o.createdAt < :createdTo
               and (:afterCreated is null
                    or o.createdAt < :afterCreated
                    or (o.createdAt = :afterCreated and o.publicId < :afterId))
             order by o.createdAt desc, o.publicId desc
            """)
    List<Order> findPage(@Param("ownerId") String ownerId,
                         @Param("statuses") Collection<OrderStatus> statuses,
                         @Param("createdFrom") Instant createdFrom,
                         @Param("createdTo") Instant createdTo,
                         @Param("afterCreated") Instant afterCreated,
                         @Param("afterId") UUID afterId,
                         Limit limit);
}
