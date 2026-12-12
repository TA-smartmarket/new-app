USE smart_market;
CREATE TABLE IF NOT EXISTS sc_catalog_cart (
    session_id VARCHAR(64) NOT NULL,
    product_id BIGINT NOT NULL,
    rfid_uid VARCHAR(255) NULL,
    PRIMARY KEY (session_id, product_id),
    UNIQUE KEY (rfid_uid),
    INDEX (product_id),
    FOREIGN KEY (session_id) REFERENCES sc_sessions(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
GRANT SELECT, INSERT, DELETE ON smart_market.sc_catalog_cart TO 'smart_market_app'@'localhost';
