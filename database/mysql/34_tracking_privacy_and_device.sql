USE t3l_restaurant;

SET @tracking_device_sql = IF(
  EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='tracking_sessions' AND column_name='device_type'),
  'SELECT 1',
  'ALTER TABLE tracking_sessions ADD COLUMN device_type VARCHAR(12) NULL'
);
PREPARE tracking_device_statement FROM @tracking_device_sql;
EXECUTE tracking_device_statement;
DEALLOCATE PREPARE tracking_device_statement;

SET @tracking_consent_sql = IF(
  EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='tracking_sessions' AND column_name='consent_revoked_at'),
  'SELECT 1',
  'ALTER TABLE tracking_sessions ADD COLUMN consent_revoked_at DATETIME(6) NULL'
);
PREPARE tracking_consent_statement FROM @tracking_consent_sql;
EXECUTE tracking_consent_statement;
DEALLOCATE PREPARE tracking_consent_statement;
