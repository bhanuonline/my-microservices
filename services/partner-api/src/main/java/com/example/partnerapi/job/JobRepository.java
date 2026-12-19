package com.example.partnerapi.job;

import org.springframework.data.domain.Limit;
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

/**
 * Job persistence. State transitions are <b>compare-and-set</b> updates: each names the
 * status it expects and returns the number of rows changed, so {@code 0} means "someone
 * else got there first" (another worker claimed it, the partner cancelled it ...).
 */
public interface JobRepository extends JpaRepository<Job, Long> {

    /**
     * @param publicId job id
     * @param ownerId  calling partner
     * @param type     job type of the endpoint being called
     * @return the job, if it is the partner's and of that type
     */
    Optional<Job> findByPublicIdAndOwnerIdAndType(UUID publicId, String ownerId, JobType type);

    /**
     * @param ownerId  partner
     * @param statuses statuses to count
     * @return jobs of the partner in those statuses
     */
    long countByOwnerIdAndStatusIn(String ownerId, Collection<JobStatus> statuses);

    /**
     * @param status status
     * @return jobs in it (metrics gauge)
     */
    long countByStatus(JobStatus status);

    /**
     * @param limit how many
     * @return oldest queued job ids (FIFO)
     */
    @Query("select j.id from Job j where j.status = com.example.partnerapi.job.JobStatus.QUEUED order by j.createdAt, j.id")
    List<Long> findQueuedIds(Limit limit);

    /**
     * QUEUED → RUNNING. Only one caller can win.
     *
     * @param id  job
     * @param now timestamp
     * @return 1 if claimed
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Job j set j.status = com.example.partnerapi.job.JobStatus.RUNNING,
                   j.startedAt = :now, j.heartbeatAt = :now, j.attempts = j.attempts + 1
             where j.id = :id and j.status = com.example.partnerapi.job.JobStatus.QUEUED""")
    int claim(@Param("id") Long id, @Param("now") Instant now);

    /**
     * Progress + liveness signal.
     *
     * @param id    job
     * @param done  units done
     * @param total units in total, if known
     * @param now   timestamp
     * @return 0 if the job is no longer RUNNING (cancelled): the worker must stop
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Job j set j.progressDone = :done, j.progressTotal = :total, j.heartbeatAt = :now
             where j.id = :id and j.status = com.example.partnerapi.job.JobStatus.RUNNING""")
    int heartbeat(@Param("id") Long id, @Param("done") int done, @Param("total") Integer total, @Param("now") Instant now);

    /**
     * RUNNING → SUCCEEDED.
     *
     * @return 0 if the job was cancelled meanwhile
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Job j set j.status = com.example.partnerapi.job.JobStatus.SUCCEEDED,
                   j.result = :result, j.resultFile = :file, j.resultSize = :size, j.resultDigest = :digest,
                   j.resultContentType = :contentType, j.resultFilename = :filename,
                   j.progressDone = :done, j.progressTotal = :done,
                   j.finishedAt = :now, j.expiresAt = :expiresAt
             where j.id = :id and j.status = com.example.partnerapi.job.JobStatus.RUNNING""")
    int succeed(@Param("id") Long id, @Param("result") String result, @Param("file") String file,
                @Param("size") Long size, @Param("digest") String digest, @Param("contentType") String contentType,
                @Param("filename") String filename, @Param("done") int done,
                @Param("now") Instant now, @Param("expiresAt") Instant expiresAt);

    /**
     * RUNNING → FAILED.
     *
     * @return 0 if the job was cancelled meanwhile
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Job j set j.status = com.example.partnerapi.job.JobStatus.FAILED,
                   j.errorCode = :code, j.errorDetail = :detail, j.finishedAt = :now, j.expiresAt = :expiresAt
             where j.id = :id and j.status = com.example.partnerapi.job.JobStatus.RUNNING""")
    int fail(@Param("id") Long id, @Param("code") String code, @Param("detail") String detail,
             @Param("now") Instant now, @Param("expiresAt") Instant expiresAt);

    /**
     * QUEUED/RUNNING → CANCELLED. A running worker notices at its next heartbeat.
     *
     * @return 0 if the job had already finished
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Job j set j.status = com.example.partnerapi.job.JobStatus.CANCELLED,
                   j.finishedAt = :now, j.expiresAt = :expiresAt
             where j.id = :id and j.status in (com.example.partnerapi.job.JobStatus.QUEUED, com.example.partnerapi.job.JobStatus.RUNNING)""")
    int cancel(@Param("id") Long id, @Param("now") Instant now, @Param("expiresAt") Instant expiresAt);

    /**
     * Crash recovery: RUNNING jobs whose worker stopped heart-beating go back to the queue.
     *
     * @param staleBefore heartbeat threshold
     * @param maxAttempts runs allowed
     * @return jobs re-queued
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Job j set j.status = com.example.partnerapi.job.JobStatus.QUEUED
             where j.status = com.example.partnerapi.job.JobStatus.RUNNING
               and j.heartbeatAt < :staleBefore and j.attempts < :maxAttempts""")
    int requeueStale(@Param("staleBefore") Instant staleBefore, @Param("maxAttempts") int maxAttempts);

    /**
     * Crash recovery: stale jobs that already used all attempts are failed (poison jobs must
     * not crash workers forever).
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Job j set j.status = com.example.partnerapi.job.JobStatus.FAILED,
                   j.errorCode = :code, j.errorDetail = :detail, j.finishedAt = :now, j.expiresAt = :expiresAt
             where j.status = com.example.partnerapi.job.JobStatus.RUNNING
               and j.heartbeatAt < :staleBefore and j.attempts >= :maxAttempts""")
    int failStale(@Param("staleBefore") Instant staleBefore, @Param("maxAttempts") int maxAttempts,
                  @Param("code") String code, @Param("detail") String detail,
                  @Param("now") Instant now, @Param("expiresAt") Instant expiresAt);

    /**
     * @param now current time
     * @return finished jobs past their retention
     */
    @Query("""
            select j from Job j where j.expiresAt < :now
               and j.status in (com.example.partnerapi.job.JobStatus.SUCCEEDED,
                                com.example.partnerapi.job.JobStatus.FAILED,
                                com.example.partnerapi.job.JobStatus.CANCELLED)""")
    List<Job> findExpired(@Param("now") Instant now);

    /**
     * Finished → EXPIRED (file already deleted). The row is kept so clients get 410, not 404.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Job j set j.status = com.example.partnerapi.job.JobStatus.EXPIRED, j.result = null,
                   j.resultFile = null
             where j.id = :id and j.status in (com.example.partnerapi.job.JobStatus.SUCCEEDED,
                   com.example.partnerapi.job.JobStatus.FAILED, com.example.partnerapi.job.JobStatus.CANCELLED)""")
    int expire(@Param("id") Long id);

    /**
     * @param before cutoff
     * @return expired rows deleted
     */
    @Transactional
    @Modifying
    @Query("delete from Job j where j.status = com.example.partnerapi.job.JobStatus.EXPIRED and j.expiresAt < :before")
    int purgeExpired(@Param("before") Instant before);
}
