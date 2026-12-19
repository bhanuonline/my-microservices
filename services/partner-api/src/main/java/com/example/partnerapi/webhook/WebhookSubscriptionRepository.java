package com.example.partnerapi.webhook;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Subscription persistence, always scoped by partner for API access. */
public interface WebhookSubscriptionRepository extends JpaRepository<WebhookSubscription, Long> {

    /**
     * @param publicId id
     * @param ownerId  partner
     * @return the partner's subscription
     */
    Optional<WebhookSubscription> findByPublicIdAndOwnerId(UUID publicId, String ownerId);

    /**
     * @param ownerId partner
     * @return all subscriptions, oldest first
     */
    List<WebhookSubscription> findByOwnerIdOrderByCreatedAtAsc(String ownerId);

    /**
     * @param ownerId partner
     * @param status  status
     * @return matching subscriptions
     */
    List<WebhookSubscription> findByOwnerIdAndStatus(String ownerId, WebhookSubscription.Status status);

    /**
     * @param ownerId partner
     * @return number of subscriptions
     */
    long countByOwnerId(String ownerId);

    /**
     * Atomic counter update (no version bump: the counter is not part of the representation).
     *
     * @param id subscription
     * @return rows updated
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update WebhookSubscription s set s.consecutiveFailures = s.consecutiveFailures + 1 where s.id = :id")
    int recordFailure(@Param("id") Long id);

    /**
     * @param id subscription
     * @return rows updated
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update WebhookSubscription s set s.consecutiveFailures = 0 where s.id = :id and s.consecutiveFailures <> 0")
    int recordSuccess(@Param("id") Long id);

    /**
     * Disables a subscription whose failure streak reached the threshold. Bumps the version, so
     * clients holding an old ETag see the change.
     *
     * @param id        subscription
     * @param threshold failures
     * @param reason    stored reason
     * @return 1 if it was disabled now
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("""
            update WebhookSubscription s set s.status = com.example.partnerapi.webhook.WebhookSubscription$Status.DISABLED,
                   s.disabledReason = :reason, s.version = s.version + 1
             where s.id = :id and s.status = com.example.partnerapi.webhook.WebhookSubscription$Status.ACTIVE
               and s.consecutiveFailures >= :threshold""")
    int disableIfFailing(@Param("id") Long id, @Param("threshold") int threshold, @Param("reason") String reason);
}
