-- Phase 3: orders placed by partners against their own catalogue.
--  * Lines SNAPSHOT sku/name/unit price at order time: later product edits, price changes or
--    deletion never alter a placed order.
--  * Keyset pagination index: (owner_id, created_at, public_id) serves
--    "WHERE owner_id = ? AND (created_at, public_id) < (?, ?) ORDER BY created_at DESC, public_id DESC".
CREATE TABLE customer_order (
    id                  BIGINT         NOT NULL AUTO_INCREMENT,
    public_id           CHAR(36)       NOT NULL,
    owner_id            VARCHAR(100)   NOT NULL,
    external_reference  VARCHAR(64),
    status              VARCHAR(20)    NOT NULL,
    currency            CHAR(3)        NOT NULL,
    total_amount        DECIMAL(19, 4) NOT NULL,
    ship_recipient      VARCHAR(100)   NOT NULL,
    ship_line1          VARCHAR(200)   NOT NULL,
    ship_line2          VARCHAR(200),
    ship_city           VARCHAR(100)   NOT NULL,
    ship_postal_code    VARCHAR(20)    NOT NULL,
    ship_country        CHAR(2)        NOT NULL,
    carrier             VARCHAR(50),
    tracking_number     VARCHAR(64),
    shipped_at          TIMESTAMP(6),
    delivered_at        TIMESTAMP(6),
    cancel_reason       VARCHAR(500),
    cancelled_at        TIMESTAMP(6),
    version             BIGINT         NOT NULL,
    created_at          TIMESTAMP(6)   NOT NULL,
    updated_at          TIMESTAMP(6)   NOT NULL,
    CONSTRAINT pk_customer_order PRIMARY KEY (id),
    CONSTRAINT uk_customer_order_public_id UNIQUE (public_id)
);
CREATE INDEX ix_order_owner_created ON customer_order (owner_id, created_at, public_id);

CREATE TABLE order_item (
    id           BIGINT         NOT NULL AUTO_INCREMENT,
    order_id     BIGINT         NOT NULL,
    line_no      INT            NOT NULL,
    product_id   CHAR(36)       NOT NULL,
    sku          VARCHAR(40)    NOT NULL,
    name         VARCHAR(200)   NOT NULL,
    quantity     INT            NOT NULL,
    unit_amount  DECIMAL(19, 4) NOT NULL,
    line_amount  DECIMAL(19, 4) NOT NULL,
    CONSTRAINT pk_order_item PRIMARY KEY (id),
    CONSTRAINT fk_order_item_order FOREIGN KEY (order_id) REFERENCES customer_order (id),
    CONSTRAINT uk_order_item_line UNIQUE (order_id, line_no)
);
