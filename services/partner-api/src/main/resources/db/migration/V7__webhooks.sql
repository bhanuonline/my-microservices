-- Webhook subscriptions, the delivery outbox and the attempt log.
--  * webhook_delivery rows are written in the SAME transaction as the business change
--    (transactional outbox): an order that rolls back never emits order.placed, and a
--    committed order always does, even if the process dies right after the commit.
--  * Signing secrets are stored AES-256-GCM encrypted (they must be recoverable to sign,
--    so they cannot be hashed like passwords).
--  * Deleting a subscription removes its deliveries and attempts (ON DELETE CASCADE).
CREATE TABLE webhook_subscription (
    id                         BIGINT        NOT NULL AUTO_INCREMENT,
    public_id                  CHAR(36)      NOT NULL,
    owner_id                   VARCHAR(100)  NOT NULL,
    url                        VARCHAR(2000) NOT NULL,
    events                     VARCHAR(500)  NOT NULL,
    description                VARCHAR(200),
    status                     VARCHAR(20)   NOT NULL,
    disabled_reason            VARCHAR(300),
    secret_enc                 VARCHAR(200)  NOT NULL,
    previous_secret_enc        VARCHAR(200),
    previous_secret_expires_at TIMESTAMP(6),
    consecutive_failures       INT           NOT NULL,
    version                    BIGINT        NOT NULL,
    created_at                 TIMESTAMP(6)  NOT NULL,
    updated_at                 TIMESTAMP(6)  NOT NULL,
    CONSTRAINT pk_webhook_subscription PRIMARY KEY (id),
    CONSTRAINT uk_webhook_subscription_public_id UNIQUE (public_id)
);
CREATE INDEX ix_webhook_subscription_owner ON webhook_subscription (owner_id, status);

CREATE TABLE webhook_delivery (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    public_id        CHAR(36)      NOT NULL,
    subscription_id  BIGINT        NOT NULL,
    event_id         CHAR(36)      NOT NULL,
    event_type       VARCHAR(50)   NOT NULL,
    payload          LONGTEXT      NOT NULL,
    status           VARCHAR(20)   NOT NULL,
    attempt_count    INT           NOT NULL,
    next_attempt_at  TIMESTAMP(6)  NOT NULL,
    locked_until     TIMESTAMP(6),
    last_status_code INT,
    last_error       VARCHAR(500),
    created_at       TIMESTAMP(6)  NOT NULL,
    delivered_at     TIMESTAMP(6),
    CONSTRAINT pk_webhook_delivery PRIMARY KEY (id),
    CONSTRAINT uk_webhook_delivery_public_id UNIQUE (public_id),
    CONSTRAINT fk_webhook_delivery_subscription FOREIGN KEY (subscription_id)
        REFERENCES webhook_subscription (id) ON DELETE CASCADE
);
CREATE INDEX ix_webhook_delivery_due ON webhook_delivery (status, next_attempt_at);
CREATE INDEX ix_webhook_delivery_sub_created ON webhook_delivery (subscription_id, created_at);

CREATE TABLE webhook_attempt (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    delivery_id      BIGINT        NOT NULL,
    attempt_no       INT           NOT NULL,
    attempted_at     TIMESTAMP(6)  NOT NULL,
    status_code      INT,
    duration_ms      BIGINT        NOT NULL,
    error            VARCHAR(500),
    response_excerpt VARCHAR(500),
    CONSTRAINT pk_webhook_attempt PRIMARY KEY (id),
    CONSTRAINT fk_webhook_attempt_delivery FOREIGN KEY (delivery_id)
        REFERENCES webhook_delivery (id) ON DELETE CASCADE
);
CREATE INDEX ix_webhook_attempt_delivery ON webhook_attempt (delivery_id);
