package com.example.partnerapi.repository;

import com.example.partnerapi.domain.IdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

/**
 * Data access for {@link IdempotencyRecord}.
 */
public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    /**
     * @param ownerId partner namespace
     * @param key     idempotency key
     * @return the record, expired or not
     */
    Optional<IdempotencyRecord> findByOwnerIdAndKey(String ownerId, String key);

    /**
     * Purges expired keys.
     *
     * @param now current time
     * @return rows deleted
     */
    @Modifying
    @Query("delete from IdempotencyRecord r where r.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
