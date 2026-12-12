USE smart_market;

ALTER TABLE trolley_accounts
    MODIFY COLUMN role ENUM('user','admin','super_admin') NOT NULL DEFAULT 'user',
    ADD COLUMN email VARCHAR(254) NULL AFTER username,
    ADD COLUMN phone VARCHAR(32) NULL AFTER email,
    ADD COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN must_change_password TINYINT(1) NOT NULL DEFAULT 0,
    ADD UNIQUE KEY uq_trolley_accounts_email (email);

CREATE TABLE IF NOT EXISTS sc_system_settings (
    setting_key VARCHAR(80) PRIMARY KEY,
    setting_value VARCHAR(512) NOT NULL,
    updated_by CHAR(36) NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT IGNORE INTO sc_system_settings(setting_key,setting_value) VALUES
    ('rfid_enabled','true'),
    ('app_checkout_enabled','true'),
    ('trolley_sessions_enabled','true'),
    ('navigation_uwb_enabled','true'),
    ('app_poll_seconds','4'),
    ('uwb_refresh_seconds','3');

CREATE TABLE IF NOT EXISTS sc_device_tokens (
    id CHAR(36) PRIMARY KEY,
    component ENUM('RFID','APP','TROLLEY','UWB') NOT NULL,
    device_id VARCHAR(80) NOT NULL,
    token_hash CHAR(64) CHARACTER SET ascii NOT NULL UNIQUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at DATETIME NULL,
    INDEX idx_device_component (component,device_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sc_component_events (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    component ENUM('RFID','APP','TROLLEY','UWB') NOT NULL,
    event_type VARCHAR(50) NOT NULL,
    device_id VARCHAR(80) NULL,
    detail VARCHAR(255) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_component_recent (component,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sc_audit_log (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    actor_account_id CHAR(36) NOT NULL,
    action VARCHAR(80) NOT NULL,
    target VARCHAR(160) NOT NULL,
    detail VARCHAR(500) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_audit_recent (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

GRANT INSERT (account_id,username,password_hash,email,phone)
    ON smart_market.trolley_accounts TO 'smart_market_app'@'localhost';
GRANT UPDATE (password_hash,must_change_password,email,phone)
    ON smart_market.trolley_accounts TO 'smart_market_app'@'localhost';
GRANT SELECT,INSERT,UPDATE ON smart_market.sc_system_settings TO 'smart_market_app'@'localhost';
GRANT SELECT,INSERT,UPDATE ON smart_market.sc_device_tokens TO 'smart_market_app'@'localhost';
GRANT SELECT,INSERT ON smart_market.sc_component_events TO 'smart_market_app'@'localhost';
GRANT SELECT,INSERT ON smart_market.sc_audit_log TO 'smart_market_app'@'localhost';
