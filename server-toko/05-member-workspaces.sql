USE smart_market;

CREATE TABLE IF NOT EXISTS member_workspaces (
    member_slug VARCHAR(20) PRIMARY KEY,
    display_name VARCHAR(80) NOT NULL,
    role_label VARCHAR(80) NOT NULL,
    external_web_url VARCHAR(2048) NULL,
    custom_params_json JSON NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT IGNORE INTO member_workspaces(member_slug,display_name,role_label,custom_params_json) VALUES
    ('dika','Dika','Backend & Payment',JSON_OBJECT()),
    ('alfaris','Alfaris','RFID & Node-RED',JSON_OBJECT()),
    ('zaki','Zaki','Mobile App',JSON_OBJECT()),
    ('hapis','Hapis','UWB & Modul',JSON_OBJECT()),
    ('yusuf','Yusuf','UWB & Modul',JSON_OBJECT());

GRANT SELECT,UPDATE ON smart_market.member_workspaces TO 'smart_market_app'@'localhost';
