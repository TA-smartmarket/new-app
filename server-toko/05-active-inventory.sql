-- Preserve shopping history while retiring inactive products and trolleys.
ALTER TABLE PRODUCTS ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE sc_trolleys ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT TRUE;
UPDATE PRODUCTS SET is_active=FALSE WHERE product_id IN (1,2,3) AND rfid_tag LIKE 'DUMMY-%';
UPDATE sc_trolleys SET is_active=FALSE WHERE id='TROLLEY-02' AND active_session IS NULL;
