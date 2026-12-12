USE smart_market;
CREATE TABLE IF NOT EXISTS sc_qris_orders (
    payment_id VARCHAR(64) PRIMARY KEY,
    qr_url VARCHAR(1024),
    attempts INT UNSIGNED NOT NULL DEFAULT 0,
    FOREIGN KEY (payment_id) REFERENCES sc_payments(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS sc_qris_items (
    payment_id VARCHAR(64) NOT NULL,
    product_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    PRIMARY KEY (payment_id,product_id),
    FOREIGN KEY (payment_id) REFERENCES sc_qris_orders(payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
GRANT SELECT, INSERT, UPDATE (qr_url,attempts) ON smart_market.sc_qris_orders TO 'smart_market_app'@'localhost';
GRANT SELECT, INSERT ON smart_market.sc_qris_items TO 'smart_market_app'@'localhost';
GRANT UPDATE (stock) ON smart_market.PRODUCTS TO 'smart_market_app'@'localhost';
