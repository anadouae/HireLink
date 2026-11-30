-- V028: classify externally imported listings and keep source application deadlines.
-- Additive migration applied to the backed-up official hirelink database on 2026-11-25.
ALTER TABLE external_job_offers
  ADD COLUMN IF NOT EXISTS work_mode VARCHAR(24) NULL,
  ADD COLUMN IF NOT EXISTS opportunity_type VARCHAR(24) NOT NULL DEFAULT 'JOB',
  ADD COLUMN IF NOT EXISTS geography_scope VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN',
  ADD COLUMN IF NOT EXISTS remote_eligibility VARCHAR(24) NOT NULL DEFAULT 'NOT_APPLICABLE',
  ADD COLUMN IF NOT EXISTS application_deadline DATE NULL,
  ADD KEY IF NOT EXISTS idx_external_offer_type_geo (opportunity_type, geography_scope, available);

ALTER TABLE catalog_listings
  ADD COLUMN IF NOT EXISTS opportunity_type VARCHAR(24) NOT NULL DEFAULT 'JOB',
  ADD COLUMN IF NOT EXISTS geography_scope VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN',
  ADD COLUMN IF NOT EXISTS remote_eligibility VARCHAR(24) NOT NULL DEFAULT 'NOT_APPLICABLE',
  ADD COLUMN IF NOT EXISTS application_deadline DATE NULL,
  ADD COLUMN IF NOT EXISTS source_attribution VARCHAR(200) NULL,
  ADD COLUMN IF NOT EXISTS source_license VARCHAR(40) NULL,
  ADD COLUMN IF NOT EXISTS source_license_url VARCHAR(500) NULL,
  ADD KEY IF NOT EXISTS idx_catalog_type_source (opportunity_type, source_code, sort_at);
