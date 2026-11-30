-- V016: External offer provenance/licensing metadata and saved job-alert subscriptions.
-- Test database only; prepared for hirelink_test verification.

ALTER TABLE external_job_offers
  ADD COLUMN IF NOT EXISTS source_attribution VARCHAR(160) NULL AFTER source,
  ADD COLUMN IF NOT EXISTS source_license VARCHAR(40) NULL AFTER source_attribution,
  ADD COLUMN IF NOT EXISTS source_license_url VARCHAR(500) NULL AFTER source_license,
  ADD COLUMN IF NOT EXISTS source_fetched_at DATETIME(6) NULL AFTER source_license_url;

CREATE TABLE IF NOT EXISTS job_alert_subscriptions (
  id BIGINT(20) NOT NULL AUTO_INCREMENT,
  user_id BIGINT(20) NOT NULL,
  keywords VARCHAR(240) NULL,
  location VARCHAR(160) NULL,
  country_code VARCHAR(8) NULL,
  contract_type VARCHAR(60) NULL,
  remote_only BIT(1) NOT NULL DEFAULT b'0',
  email_enabled BIT(1) NOT NULL DEFAULT b'1',
  active BIT(1) NOT NULL DEFAULT b'1',
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  last_sent_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  KEY idx_job_alert_user_active (user_id, active),
  KEY idx_job_alert_location (country_code, location)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
