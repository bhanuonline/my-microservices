-- Idempotency-Key store (draft-ietf-httpapi-idempotency-key-header).
--  * Keys are namespaced per partner: (owner_id, idem_key) is unique, so partners cannot
--    collide with, or probe, each other's keys.
--  * request_hash = SHA-256 of operation + canonical request body; a reused key with a
--    different payload is rejected (422) instead of silently returning the old result.
--  * state IN_PROGRESS acts as a lock; locked_until lets a crashed request's key be taken over.
--  * Only successful responses are stored; failures release the key so it can be retried.
--  * Rows expire after the configured TTL (24h) and are purged by a scheduled job.
CREATE TABLE idempotency_record (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    owner_id          VARCHAR(100)  NOT NULL,
    idem_key          VARCHAR(255)  NOT NULL,
    request_hash      CHAR(64)      NOT NULL,
    state             VARCHAR(20)   NOT NULL,
    response_status   INT,
    response_location VARCHAR(500),
    response_etag     VARCHAR(100),
    response_body     LONGTEXT,
    locked_until      TIMESTAMP(6)  NOT NULL,
    expires_at        TIMESTAMP(6)  NOT NULL,
    created_at        TIMESTAMP(6)  NOT NULL,
    version           BIGINT        NOT NULL,
    CONSTRAINT pk_idempotency_record PRIMARY KEY (id),
    CONSTRAINT uk_idempotency_owner_key UNIQUE (owner_id, idem_key)
);
CREATE INDEX ix_idempotency_expires ON idempotency_record (expires_at);
