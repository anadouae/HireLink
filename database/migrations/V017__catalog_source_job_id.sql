-- Identifiant source pour fusion cache importé et recherche Web live.
SET @db := DATABASE();
SET @sql := IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA=@db AND TABLE_NAME='catalog_listings' AND COLUMN_NAME='source_job_id'),
  'SELECT 1',
  'ALTER TABLE catalog_listings ADD COLUMN source_job_id VARCHAR(160) NULL AFTER source_code'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA=@db AND TABLE_NAME='catalog_listings' AND INDEX_NAME='idx_catalog_source_job'),
  'SELECT 1',
  'CREATE INDEX idx_catalog_source_job ON catalog_listings (source_code, source_job_id)'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
