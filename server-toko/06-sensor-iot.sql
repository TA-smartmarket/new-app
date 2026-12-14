-- Data sensor dari MQTT. received_at selalu jam server (UTC) saat pesan tiba,
-- bukan jam perangkat, jadi ESP32 tidak perlu memiliki jam yang sama.
CREATE TABLE IF NOT EXISTS sc_weight_events (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    trolley_id VARCHAR(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    session_id VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL,
    device_id VARCHAR(80) NOT NULL,
    boot_id VARCHAR(16) NOT NULL,
    seq BIGINT UNSIGNED NOT NULL,
    event VARCHAR(40) NOT NULL,
    rfid_uid VARCHAR(50) NULL,
    weight_g DECIMAL(10,1) NULL,
    delta_g DECIMAL(10,1) NULL,
    stable BOOLEAN NULL,
    device_uptime_ms BIGINT UNSIGNED NULL,
    received_at DATETIME(3) NOT NULL,
    UNIQUE KEY uq_weight_message (device_id, boot_id, seq),
    KEY idx_weight_trolley (trolley_id, received_at),
    KEY idx_weight_session (session_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sc_trolley_positions (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    trolley_id VARCHAR(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    x_m DECIMAL(7,3) NOT NULL,
    y_m DECIMAL(7,3) NOT NULL,
    quality DECIMAL(4,3) NULL,
    received_at DATETIME(3) NOT NULL,
    KEY idx_position_trolley (trolley_id, received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
