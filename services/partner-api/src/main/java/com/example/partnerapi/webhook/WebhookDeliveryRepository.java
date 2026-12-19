package com.example.partnerapi.webhook;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Delivery outbox. State changes are compare-and-set updates. */
public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, Long> {

    /**
     * @param now current time
     * @param limit how many
     * @return ids of due deliveries of ACTIVE subscriptions, most overdue first
     */
    @Query("""
            select d.id from WebhookDelivery d
             where d.status = com.example.partnerapi.webhook.WebhookDelivery$Status.PENDING
               and d.nextAttemptAt <= :now
               and d.subscription.status = com.example.partnerapi.webhook.WebhookSubscription$Status.ACTIVE
             order by d.nextAttemptAt""")
    List<Long> findDueIds(@Param("now") Instant now, Limit limit);

    /**
     * PENDING → DELIVERING with a lease; only one dispatcher wins.
     *
     * @return 1 if claimed
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("""
            update WebhookDelivery d set d.status = com.example.partnerapi.webhook.WebhookDelivery$Status.DELIVERING,
                   d.lockedUntil = :leaseUntil
             where d.id = :id and d.status = com.example.partnerapi.webhook.WebhookDelivery$Status.PENDING""")
    int claim(@Param("id") Long id, @Param("leaseUntil") Instant leaseUntil);

    /**
     * Records an attempt's outcome.
     *
     * @return rows updated
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("""
            update WebhookDelivery d set d.status = :status, d.attemptCount = :attempts, d.nextAttemptAt = :next,
                   d.lastStatusCode = :code, d.lastError = :error, d.deliveredAt = :deliveredAt, d.lockedUntil = null
             where d.id = :id and d.status = com.example.partnerapi.webhook.WebhookDelivery$Status.DELIVERING""")
    int finishAttempt(@Param("id") Long id, @Param("status") WebhookDelivery.Status status, @Param("attempts") int attempts,
                      @Param("next") Instant next, @Param("code") Integer code, @Param("error") String error,
                      @Param("deliveredAt") Instant deliveredAt);

    /**
     * Crash recovery: deliveries whose lease ran out go back to PENDING.
     *
     * @param now current time
     * @return rows recovered
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("""
            update WebhookDelivery d set d.status = com.example.partnerapi.webhook.WebhookDelivery$Status.PENDING,
                   d.lockedUntil = null
             where d.status = com.example.partnerapi.webhook.WebhookDelivery$Status.DELIVERING and d.lockedUntil < :now""")
    int releaseExpiredLeases(@Param("now") Instant now);

    /**
     * Manual redelivery: a fresh retry budget, due now.
     *
     * @return 1 unless the delivery is being sent right now
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("""
            update WebhookDelivery d set d.status = com.example.partnerapi.webhook.WebhookDelivery$Status.PENDING,
                   d.attemptCount = 0, d.nextAttemptAt = :now
             where d.id = :id and d.status <> com.example.partnerapi.webhook.WebhookDelivery$Status.DELIVERING""")
    int resetForRedelivery(@Param("id") Long id, @Param("now") Instant now);

    /**
     * @param publicId     delivery id
     * @param subscription owning subscription
     * @return the delivery with its attempts
     */
    @EntityGraph(attributePaths = "attempts")
    Optional<WebhookDelivery> findByPublicIdAndSubscription(UUID publicId, WebhookSubscription subscription);

    /**
     * @param subscription subscription
     * @param statuses     statuses to include
     * @param limit        page size
     * @return newest deliveries first
     */
    List<WebhookDelivery> findBySubscriptionAndStatusInOrderByCreatedAtDescIdDesc(
            WebhookSubscription subscription, Collection<WebhookDelivery.Status> statuses, Limit limit);

    /**
     * Retention: drops finished deliveries (attempts cascade in the database).
     *
     * @param before cutoff
     * @return rows deleted
     */
    @Transactional
    @Modifying
    @Query("""
            delete from WebhookDelivery d where d.createdAt < :before
               and d.status in (com.example.partnerapi.webhook.WebhookDelivery$Status.DELIVERED,
                                com.example.partnerapi.webhook.WebhookDelivery$Status.FAILED)""")
    int purgeFinished(@Param("before") Instant before);

    /** @return deliveries waiting to be sent (metrics gauge) */
    @Query("select count(d) from WebhookDelivery d where d.status = com.example.partnerapi.webhook.WebhookDelivery$Status.PENDING")
    long countPending();

    /** @return creation time of the oldest pending delivery, or null (metrics gauge) */
    @Query("select min(d.createdAt) from WebhookDelivery d where d.status = com.example.partnerapi.webhook.WebhookDelivery$Status.PENDING")
    java.time.Instant oldestPendingCreatedAt();
}
