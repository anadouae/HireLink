-- Cycle de vie par séance, séquestre, reports par séance, pénalités expert, cas exceptionnels, réglages.
-- Migration strictement additive : aucune table ni colonne existante n'est supprimée ou renommée.

ALTER TABLE prep_reservations ADD COLUMN IF NOT EXISTS charter_accepted TINYINT(1) NOT NULL DEFAULT 0;
ALTER TABLE prep_reservations ADD COLUMN IF NOT EXISTS charter_accepted_at DATETIME(6) NULL;
ALTER TABLE prep_reservations ADD COLUMN IF NOT EXISTS pack_ends_at DATETIME(6) NULL;
ALTER TABLE prep_reservations ADD COLUMN IF NOT EXISTS refunded_total DECIMAL(10,2) NOT NULL DEFAULT 0.00;
ALTER TABLE prep_reservations ADD COLUMN IF NOT EXISTS finalized_at DATETIME(6) NULL;

ALTER TABLE trainers ADD COLUMN IF NOT EXISTS penalty_strikes INT NOT NULL DEFAULT 0;
ALTER TABLE trainers ADD COLUMN IF NOT EXISTS suspended TINYINT(1) NOT NULL DEFAULT 0;
ALTER TABLE trainers ADD COLUMN IF NOT EXISTS suspended_at DATETIME(6) NULL;
ALTER TABLE trainers ADD COLUMN IF NOT EXISTS commitment_accepted TINYINT(1) NOT NULL DEFAULT 0;
ALTER TABLE trainers ADD COLUMN IF NOT EXISTS commitment_accepted_at DATETIME(6) NULL;

CREATE TABLE IF NOT EXISTS prep_sessions (
  id BIGINT NOT NULL AUTO_INCREMENT,
  reservation_id BIGINT NOT NULL,
  session_no INT NOT NULL,
  starts_at DATETIME(6) NULL,
  ends_at DATETIME(6) NULL,
  title VARCHAR(200) NULL,
  minutes INT NOT NULL DEFAULT 60,
  status VARCHAR(24) NOT NULL DEFAULT 'PLANNED',
  reschedule_used TINYINT(1) NOT NULL DEFAULT 0,
  reminder_sent_at DATETIME(6) NULL,
  limit_warned_at DATETIME(6) NULL,
  completed_at DATETIME(6) NULL,
  auto_validated TINYINT(1) NOT NULL DEFAULT 0,
  incident_type VARCHAR(32) NULL,
  incident_note VARCHAR(1000) NULL,
  incident_at DATETIME(6) NULL,
  cancelled_by_expert TINYINT(1) NOT NULL DEFAULT 0,
  refunded_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  refunded_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_prep_session_res_no (reservation_id, session_no),
  KEY idx_prep_session_starts (starts_at, status),
  CONSTRAINT fk_prep_session_res FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS prep_refunds (
  id BIGINT NOT NULL AUTO_INCREMENT,
  reservation_id BIGINT NOT NULL,
  session_id BIGINT NULL,
  session_no INT NULL,
  trainer_id BIGINT NULL,
  amount DECIMAL(10,2) NOT NULL,
  reason VARCHAR(40) NOT NULL,
  provider_ref VARCHAR(80) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_prep_refund_res (reservation_id, created_at),
  CONSTRAINT fk_prep_refund_res FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS prep_exceptional_cases (
  id BIGINT NOT NULL AUTO_INCREMENT,
  reservation_id BIGINT NOT NULL,
  session_id BIGINT NULL,
  session_no INT NULL,
  candidate_user_id BIGINT NULL,
  trainer_id BIGINT NULL,
  opened_by_user_id BIGINT NULL,
  motif VARCHAR(120) NOT NULL,
  justification TEXT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
  decision_note VARCHAR(1000) NULL,
  resolution VARCHAR(40) NULL,
  decided_by_user_id BIGINT NULL,
  decided_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_prep_exc_status (status, created_at),
  CONSTRAINT fk_prep_exc_res FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS prep_settings (
  id BIGINT NOT NULL,
  min_weekly_minutes INT NOT NULL DEFAULT 360,
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO prep_settings (id, min_weekly_minutes) VALUES (1, 360);
