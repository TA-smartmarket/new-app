ALTER TABLE trolley_accounts ADD COLUMN full_name VARCHAR(120) NULL AFTER email;
GRANT INSERT (full_name) ON smart_market.trolley_accounts TO 'smart_market_app'@'localhost';
