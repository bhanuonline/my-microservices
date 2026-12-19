-- Demo data so GET /v1/products returns something on a fresh boot.
INSERT INTO product (public_id, sku, name, description, category, price_amount, price_currency,
                     stock_quantity, status, version, deleted, created_at, updated_at)
VALUES
('0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a01', 'LAP-PRO-14', 'Laptop Pro 14', '14-inch laptop, 16 GB RAM', 'ELECTRONICS', 129999.0000, 'INR', 25, 'ACTIVE', 0, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a02', 'PHN-X-128',  'Phone X 128GB', 'Flagship phone',            'ELECTRONICS',  79999.0000, 'INR', 60, 'ACTIVE', 0, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03', 'BK-DDD-01',  'Domain-Driven Design', 'Hardcover book',     'BOOKS',         3499.0000, 'INR', 120, 'ACTIVE', 0, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a04', 'TS-BLK-M',   'T-Shirt Black M', NULL,                      'APPAREL',        799.0000, 'INR', 0,   'OUT_OF_STOCK', 0, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a05', 'HP-NC-200',  'Headphones NC200', 'Noise cancelling',       'ELECTRONICS',    149.9900, 'USD', 40, 'DRAFT', 0, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
