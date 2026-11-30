DROP INDEX idx_catalog_source_job ON catalog_listings;
ALTER TABLE catalog_listings DROP COLUMN source_job_id;
