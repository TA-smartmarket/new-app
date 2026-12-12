-- Jalankan sebagai pengelola smart_market. Akun aplikasi sudah tersedia.
USE smart_market;

CREATE TABLE IF NOT EXISTS sc_migrations (
    name VARCHAR(64) PRIMARY KEY,
    applied_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS sc_trolleys (
    id VARCHAR(80) PRIMARY KEY,
    active_session VARCHAR(64) UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS sc_sessions (
    id VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(80) NOT NULL,
    trolley_id VARCHAR(80) NOT NULL,
    state ENUM('OPEN','CLOSED') NOT NULL,
    INDEX (user_id),
    FOREIGN KEY (trolley_id) REFERENCES sc_trolleys(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

-- Produk latihan dipertahankan sampai EPC dipetakan ke katalog PRODUCTS.
CREATE TABLE IF NOT EXISTS sc_legacy_products (
    id BIGINT PRIMARY KEY,
    sku VARCHAR(128) NOT NULL,
    name VARCHAR(255) NOT NULL,
    price_idr BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS sc_units (
    epc VARCHAR(128) PRIMARY KEY,
    product_id BIGINT NOT NULL,
    held_by VARCHAR(64),
    FOREIGN KEY (product_id) REFERENCES sc_legacy_products(id),
    FOREIGN KEY (held_by) REFERENCES sc_sessions(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS sc_cart_items (
    session_id VARCHAR(64) NOT NULL,
    epc VARCHAR(128) NOT NULL UNIQUE,
    PRIMARY KEY (session_id, epc),
    FOREIGN KEY (session_id) REFERENCES sc_sessions(id),
    FOREIGN KEY (epc) REFERENCES sc_units(epc)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS sc_payments (
    id VARCHAR(64) PRIMARY KEY,
    session_id VARCHAR(64) NOT NULL UNIQUE,
    jumlah_barang BIGINT NOT NULL,
    total_idr BIGINT NOT NULL,
    status ENUM('PENDING','PAID','CANCELLED') NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    paid_at DATETIME,
    FOREIGN KEY (session_id) REFERENCES sc_sessions(id),
    CHECK ((status='PAID') = (paid_at IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS sc_payment_items (
    payment_id VARCHAR(64) NOT NULL,
    name VARCHAR(255) NOT NULL,
    unit_price BIGINT NOT NULL,
    quantity BIGINT NOT NULL,
    PRIMARY KEY (payment_id, name, unit_price),
    FOREIGN KEY (payment_id) REFERENCES sc_payments(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

GRANT SELECT ON smart_market.sc_migrations TO 'smart_market_app'@'localhost';
GRANT SELECT, UPDATE (active_session) ON smart_market.sc_trolleys TO 'smart_market_app'@'localhost';
GRANT SELECT, INSERT, UPDATE (state) ON smart_market.sc_sessions TO 'smart_market_app'@'localhost';
GRANT SELECT ON smart_market.sc_legacy_products TO 'smart_market_app'@'localhost';
GRANT SELECT, UPDATE (held_by) ON smart_market.sc_units TO 'smart_market_app'@'localhost';
GRANT SELECT, INSERT, DELETE ON smart_market.sc_cart_items TO 'smart_market_app'@'localhost';
GRANT SELECT, INSERT, UPDATE (status,paid_at) ON smart_market.sc_payments TO 'smart_market_app'@'localhost';
GRANT SELECT, INSERT ON smart_market.sc_payment_items TO 'smart_market_app'@'localhost';
