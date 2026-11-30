-- T04 : étapes de pipeline par offre · T07 : départements d'entreprise
CREATE TABLE IF NOT EXISTS organization_departments (
  id BIGINT NOT NULL AUTO_INCREMENT,
  organization_id BIGINT NOT NULL,
  name VARCHAR(80) NOT NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_org_dept_name (organization_id, name),
  KEY idx_org_dept_org (organization_id),
  CONSTRAINT fk_org_dept_org FOREIGN KEY (organization_id) REFERENCES organizations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS offer_pipeline_stages (
  id BIGINT NOT NULL AUTO_INCREMENT,
  job_offer_id BIGINT NOT NULL,
  label VARCHAR(80) NOT NULL,
  candidate_label VARCHAR(80) NULL,
  position_index INT NOT NULL,
  system_code VARCHAR(32) NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_ops_offer (job_offer_id),
  KEY idx_ops_offer_pos (job_offer_id, position_index),
  CONSTRAINT fk_ops_offer FOREIGN KEY (job_offer_id) REFERENCES job_offers (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Colonnes nullable : offres / candidatures existantes inchangées
SET @db := DATABASE();
SET @sql := (
  SELECT IF(
    EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='job_offers' AND COLUMN_NAME='department_id'),
    'SELECT 1',
    'ALTER TABLE job_offers ADD COLUMN department_id BIGINT NULL, ADD KEY idx_offer_dept (department_id)'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := (
  SELECT IF(
    EXISTS(SELECT 1 FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='job_offers' AND CONSTRAINT_NAME='fk_offer_dept'),
    'SELECT 1',
    'ALTER TABLE job_offers ADD CONSTRAINT fk_offer_dept FOREIGN KEY (department_id) REFERENCES organization_departments (id)'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := (
  SELECT IF(
    EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='applications' AND COLUMN_NAME='pipeline_stage_id'),
    'SELECT 1',
    'ALTER TABLE applications ADD COLUMN pipeline_stage_id BIGINT NULL, ADD KEY idx_app_stage (pipeline_stage_id)'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := (
  SELECT IF(
    EXISTS(SELECT 1 FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='applications' AND CONSTRAINT_NAME='fk_app_pipeline_stage'),
    'SELECT 1',
    'ALTER TABLE applications ADD CONSTRAINT fk_app_pipeline_stage FOREIGN KEY (pipeline_stage_id) REFERENCES offer_pipeline_stages (id)'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Amorçage des 4 étapes système pour chaque offre sans pipeline
INSERT INTO offer_pipeline_stages (job_offer_id, label, candidate_label, position_index, system_code, active, created_at)
SELECT o.id, 'Reçues', 'Candidature reçue', 10, 'SUBMITTED', 1, CURRENT_TIMESTAMP(6)
FROM job_offers o
WHERE NOT EXISTS (SELECT 1 FROM offer_pipeline_stages s WHERE s.job_offer_id = o.id);

INSERT INTO offer_pipeline_stages (job_offer_id, label, candidate_label, position_index, system_code, active, created_at)
SELECT o.id, 'Présélection', 'En cours d''examen', 20, 'SCREENING', 1, CURRENT_TIMESTAMP(6)
FROM job_offers o
WHERE NOT EXISTS (SELECT 1 FROM offer_pipeline_stages s WHERE s.job_offer_id = o.id AND s.system_code = 'SCREENING');

INSERT INTO offer_pipeline_stages (job_offer_id, label, candidate_label, position_index, system_code, active, created_at)
SELECT o.id, 'Shortlist', 'Présélectionnée', 30, 'SHORTLISTED', 1, CURRENT_TIMESTAMP(6)
FROM job_offers o
WHERE NOT EXISTS (SELECT 1 FROM offer_pipeline_stages s WHERE s.job_offer_id = o.id AND s.system_code = 'SHORTLISTED');

INSERT INTO offer_pipeline_stages (job_offer_id, label, candidate_label, position_index, system_code, active, created_at)
SELECT o.id, 'Entretien', 'Entretien', 40, 'INTERVIEW', 1, CURRENT_TIMESTAMP(6)
FROM job_offers o
WHERE NOT EXISTS (SELECT 1 FROM offer_pipeline_stages s WHERE s.job_offer_id = o.id AND s.system_code = 'INTERVIEW');

-- Relier les candidatures actives à l'étape correspondant à leur statut
UPDATE applications a
INNER JOIN offer_pipeline_stages s
  ON s.job_offer_id = a.job_offer_id
 AND s.system_code = a.status
 AND s.active = 1
SET a.pipeline_stage_id = s.id
WHERE a.pipeline_stage_id IS NULL
  AND a.status IN ('SUBMITTED','SCREENING','SHORTLISTED','INTERVIEW');
