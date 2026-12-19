-- Phase 5: idempotent consumer.
-- A record is processed at most once per consumer group: the INSERT below fails with a duplicate
-- key on a redelivery, inside the same transaction as the balance update → all-or-nothing.
CREATE TABLE IF NOT EXISTS processed_events (
    consumer_group VARCHAR(100) NOT NULL,
    event_id       VARCHAR(100) NOT NULL,
    processed_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (consumer_group, event_id)
);

CREATE TABLE IF NOT EXISTS wallet_balance (
    account_id VARCHAR(100)   NOT NULL PRIMARY KEY,
    balance    DECIMAL(19, 2) NOT NULL
);
