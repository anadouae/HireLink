-- Roll back V028 columns and indexes. Run only on the same test schema.
ALTER TABLE catalog_listings
  DROP INDEX IF EXISTS idx_catalog_type_source,
  DROP COLUMN IF EXISTS application_deadline,
  DROP COLUMN IF EXISTS remote_eligibility,
  DROP COLUMN IF EXISTS geography_scope,
  DROP COLUMN IF EXISTS opportunity_type,
  DROP COLUMN IF EXISTS source_license_url,
  DROP COLUMN IF EXISTS source_license,
  DROP COLUMN IF EXISTS source_attribution;

ALTER TABLE external_job_offers
  DROP INDEX IF EXISTS idx_external_offer_type_geo,
  DROP COLUMN IF EXISTS application_deadline,
  DROP COLUMN IF EXISTS remote_eligibility,
  DROP COLUMN IF EXISTS geography_scope,
  DROP COLUMN IF EXISTS opportunity_type,
  DROP COLUMN IF EXISTS work_mode;
