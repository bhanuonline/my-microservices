-- Phase 2: every product belongs to exactly one partner (the OAuth2 client_id of its creator).
--  * Partners only ever see / modify their own products (object-level authorization).
--  * SKU uniqueness becomes per partner: two partners may both sell "TS-BLK-M".
--    Still enforced across deleted rows, so a partner never reuses one of its own SKUs.
ALTER TABLE product ADD COLUMN owner_id VARCHAR(100);

UPDATE product SET owner_id = 'partner-acme';
UPDATE product SET owner_id = 'partner-globex'
 WHERE public_id IN ('0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a04', '0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a05');

ALTER TABLE product MODIFY COLUMN owner_id VARCHAR(100) NOT NULL;

ALTER TABLE product DROP CONSTRAINT uk_product_sku;
ALTER TABLE product ADD CONSTRAINT uk_product_owner_sku UNIQUE (owner_id, sku);
