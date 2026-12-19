-- Asynchronous jobs (report generation, file imports). The table doubles as a durable queue:
--  * status QUEUED rows are claimed with a conditional UPDATE ... WHERE status = 'QUEUED', so
--    two workers (threads or instances) can never run the same job;
--  * RUNNING jobs write heartbeat_at; a stale heartbeat means the worker died and the job is
--    re-queued (attempts < max) or failed;
--  * every state change is a conditional UPDATE, so a cancel can't be overwritten by a
--    worker finishing at the same moment.
-- Files live in the job storage directory under names derived from public_id only.
CREATE TABLE job (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    public_id           CHAR(36)      NOT NULL,
    owner_id            VARCHAR(100)  NOT NULL,
    type                VARCHAR(30)   NOT NULL,
    status              VARCHAR(20)   NOT NULL,
    params              LONGTEXT      NOT NULL,
    attempts            INT           NOT NULL,
    progress_done       INT           NOT NULL,
    progress_total      INT,
    result              LONGTEXT,
    result_file         VARCHAR(100),
    result_size         BIGINT,
    result_digest       VARCHAR(100),
    result_content_type VARCHAR(100),
    result_filename     VARCHAR(200),
    error_code          VARCHAR(20),
    error_detail        VARCHAR(500),
    created_at          TIMESTAMP(6)  NOT NULL,
    started_at          TIMESTAMP(6),
    heartbeat_at        TIMESTAMP(6),
    finished_at         TIMESTAMP(6),
    expires_at          TIMESTAMP(6),
    CONSTRAINT pk_job PRIMARY KEY (id),
    CONSTRAINT uk_job_public_id UNIQUE (public_id)
);
CREATE INDEX ix_job_status_created ON job (status, created_at);
CREATE INDEX ix_job_owner_status ON job (owner_id, status);
