-- R016: Rollback V016.

DROP TABLE IF EXISTS job_alert_subscriptions;

ALTER TABLE external_job_offers
  DROP COLUMN IF EXISTS source_fetched_at,
  DROP COLUMN IF EXISTS source_license_url,
  DROP COLUMN IF EXISTS source_license,
  DROP COLUMN IF EXISTS source_attribution;
