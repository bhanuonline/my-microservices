-- Products exposed to partners.
--  * public_id  : the identifier clients see (UUID). The numeric PK never leaves the service,
--                 so ids are not guessable/enumerable (OWASP API1 - BOLA).
--  * version    : optimistic-lock counter, surfaced as the HTTP ETag.
--  * deleted    : soft delete; rows stay for audit, API treats them as gone (404).
--  * sku        : unique across live AND deleted rows, so a SKU is never silently reused.
CREATE TABLE product (
    id             BIGINT         NOT NULL AUTO_INCREMENT,
    public_id      CHAR(36)       NOT NULL,
    sku            VARCHAR(40)    NOT NULL,
    name           VARCHAR(200)   NOT NULL,
    description    VARCHAR(2000),
    category       VARCHAR(60)    NOT NULL,
    price_amount   DECIMAL(19, 4) NOT NULL,
    price_currency CHAR(3)        NOT NULL,
    stock_quantity INT            NOT NULL,
    status         VARCHAR(20)    NOT NULL,
    version        BIGINT         NOT NULL,
    deleted        BOOLEAN        NOT NULL DEFAULT FALSE,
    created_at     TIMESTAMP(6)   NOT NULL,
    updated_at     TIMESTAMP(6)   NOT NULL,
    CONSTRAINT pk_product PRIMARY KEY (id),
    CONSTRAINT uk_product_public_id UNIQUE (public_id),
    CONSTRAINT uk_product_sku UNIQUE (sku)
);

CREATE INDEX ix_product_category_status ON product (category, status);
CREATE INDEX ix_product_created_at ON product (created_at);
