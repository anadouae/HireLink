-- V044 : modèle de vérification professionnelle (dossiers, preuves, décisions, spécialités).
-- Migration strictement additive : aucune table ni colonne existante n'est supprimée, renommée ou remise à zéro.
-- Les anciens indicateurs (organizations.verified, trainers.verification_status, …) restent la passerelle
-- de compatibilité ; les nouvelles tables deviennent la source du dossier et de son historique.
-- Idempotent : peut être rejoué sans créer de doublon (NOT EXISTS + clés uniques).

CREATE TABLE IF NOT EXISTS verification_cases (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  case_type VARCHAR(16) NOT NULL,
  organization_id BIGINT NULL,
  trainer_id BIGINT NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'NOT_STARTED',
  submitted_at DATETIME(6) NULL,
  last_decision_at DATETIME(6) NULL,
  decided_by_user_id BIGINT NULL,
  decision_note VARCHAR(2000) NULL,
  next_review_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_verification_case_user_type (user_id, case_type),
  KEY idx_verification_case_status (status, case_type),
  KEY idx_verification_case_org (organization_id),
  KEY idx_verification_case_trainer (trainer_id),
  CONSTRAINT fk_verification_case_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT fk_verification_case_org FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE SET NULL,
  CONSTRAINT fk_verification_case_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE SET NULL,
  CONSTRAINT fk_verification_case_decider FOREIGN KEY (decided_by_user_id) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS verification_evidence (
  id BIGINT NOT NULL AUTO_INCREMENT,
  case_id BIGINT NOT NULL,
  owner_user_id BIGINT NOT NULL,
  kind VARCHAR(24) NOT NULL,
  purpose VARCHAR(200) NULL,
  specialty_code VARCHAR(32) NULL,
  scope VARCHAR(20) NOT NULL DEFAULT 'CASE',
  declared_label VARCHAR(200) NULL,
  storage_key VARCHAR(255) NULL,
  file_name VARCHAR(200) NULL,
  file_size INT NOT NULL DEFAULT 0,
  mime_type VARCHAR(80) NULL,
  link_url VARCHAR(500) NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'FOURNI',
  reviewed_by_user_id BIGINT NULL,
  reviewed_at DATETIME(6) NULL,
  refusal_reason VARCHAR(1000) NULL,
  expires_at DATETIME(6) NULL,
  replaces_evidence_id BIGINT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_verification_evidence_case (case_id, status),
  KEY idx_verification_evidence_owner (owner_user_id),
  KEY idx_verification_evidence_specialty (specialty_code),
  CONSTRAINT fk_verification_evidence_case FOREIGN KEY (case_id) REFERENCES verification_cases (id) ON DELETE CASCADE,
  CONSTRAINT fk_verification_evidence_owner FOREIGN KEY (owner_user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT fk_verification_evidence_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES users (id) ON DELETE SET NULL,
  CONSTRAINT fk_verification_evidence_replaces FOREIGN KEY (replaces_evidence_id) REFERENCES verification_evidence (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS verification_specialties (
  id BIGINT NOT NULL AUTO_INCREMENT,
  trainer_id BIGINT NOT NULL,
  specialty_code VARCHAR(32) NOT NULL,
  label VARCHAR(120) NOT NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
  submitted_at DATETIME(6) NULL,
  decided_at DATETIME(6) NULL,
  decided_by_user_id BIGINT NULL,
  note VARCHAR(1000) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_verification_specialty (trainer_id, specialty_code),
  KEY idx_verification_specialty_status (status),
  CONSTRAINT fk_verification_specialty_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE,
  CONSTRAINT fk_verification_specialty_decider FOREIGN KEY (decided_by_user_id) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS verification_decisions (
  id BIGINT NOT NULL AUTO_INCREMENT,
  case_id BIGINT NOT NULL,
  evidence_id BIGINT NULL,
  specialty_id BIGINT NULL,
  actor_user_id BIGINT NULL,
  action VARCHAR(40) NOT NULL,
  from_status VARCHAR(32) NULL,
  to_status VARCHAR(32) NULL,
  reason VARCHAR(2000) NULL,
  checked_items VARCHAR(1000) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_verification_decision_case (case_id, created_at),
  CONSTRAINT fk_verification_decision_case FOREIGN KEY (case_id) REFERENCES verification_cases (id) ON DELETE CASCADE,
  CONSTRAINT fk_verification_decision_evidence FOREIGN KEY (evidence_id) REFERENCES verification_evidence (id) ON DELETE SET NULL,
  CONSTRAINT fk_verification_decision_specialty FOREIGN KEY (specialty_id) REFERENCES verification_specialties (id) ON DELETE SET NULL,
  CONSTRAINT fk_verification_decision_actor FOREIGN KEY (actor_user_id) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ------------------------------------------------------------------ reprise des dossiers existants

-- Recruteurs : un dossier par compte. Une organisation déjà vérifiée (validation administrative ou registre ICE)
-- est reprise comme approuvée ; une organisation non vérifiée démarre en brouillon. Aucun compte n'est approuvé
-- sur la seule base de son adresse e-mail.
INSERT INTO verification_cases
  (user_id, case_type, organization_id, status, submitted_at, last_decision_at, decision_note, created_at, updated_at)
SELECT g.user_id, 'RECRUITER', g.org_id,
       CASE WHEN g.approved = 1 THEN 'APPROVED' ELSE 'DRAFT' END,
       g.first_at,
       g.approved_at,
       CASE WHEN g.approved = 1 THEN 'Reprise des validations existantes lors de la migration V044.' END,
       g.first_at, g.last_at
FROM (
  SELECT u.id AS user_id,
         MIN(o.id) AS org_id,
         MAX(CASE WHEN o.verified = 1 THEN 1 ELSE 0 END) AS approved,
         MIN(o.created_at) AS first_at,
         MAX(CASE WHEN o.verified = 1 THEN COALESCE(o.ice_checked_at, o.created_at) END) AS approved_at,
         MAX(o.created_at) AS last_at
  FROM users u
  JOIN memberships m ON m.user_id = u.id AND m.active = 1
  JOIN organizations o ON o.id = m.organization_id
  WHERE u.role = 'RECRUTEUR'
  GROUP BY u.id
) g
WHERE NOT EXISTS (
  SELECT 1 FROM verification_cases c WHERE c.user_id = g.user_id AND c.case_type = 'RECRUITER'
);

-- Experts : dossier dans l'état réellement connu. Les experts approuvés restent approuvés ;
-- un expert avec justificatifs mais non validé est en attente ; sinon le dossier est un brouillon.
INSERT INTO verification_cases
  (user_id, case_type, trainer_id, status, submitted_at, last_decision_at, decided_by_user_id, decision_note, created_at, updated_at)
SELECT t.user_id, 'EXPERT', t.id,
       CASE
         WHEN t.verification_status = 'APPROVED' THEN 'APPROVED'
         WHEN t.verification_status = 'REJECTED' THEN 'REJECTED'
         WHEN EXISTS (SELECT 1 FROM expert_proofs p WHERE p.trainer_id = t.id) THEN 'PENDING'
         ELSE 'DRAFT'
       END,
       COALESCE(t.verified_at, t.created_at),
       t.verified_at,
       t.verified_by_user_id,
       t.verification_note,
       t.created_at, t.updated_at
FROM trainers t
WHERE t.user_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM verification_cases c WHERE c.user_id = t.user_id AND c.case_type = 'EXPERT'
  );

INSERT INTO verification_decisions
  (case_id, actor_user_id, action, from_status, to_status, reason, created_at)
SELECT c.id, c.decided_by_user_id,
       CASE WHEN c.status = 'APPROVED' THEN 'BACKFILL_APPROVED' ELSE 'BACKFILL_DECISION' END,
       'NOT_STARTED', c.status,
       'Reprise de l''état de vérification existant lors de la migration V044.',
       COALESCE(c.last_decision_at, c.updated_at)
FROM verification_cases c
WHERE c.status IN ('APPROVED', 'REJECTED')
  AND NOT EXISTS (
    SELECT 1 FROM verification_decisions d WHERE d.case_id = c.id AND d.action LIKE 'BACKFILL_%'
  );

-- Spécialités déjà proposées : reprises depuis les domaines/packs choisis. Seul un expert approuvé
-- conserve des spécialités approuvées ; les autres restent à vérifier.
INSERT INTO verification_specialties
  (trainer_id, specialty_code, label, status, submitted_at, decided_at, decided_by_user_id, created_at, updated_at)
SELECT t.id, 'CV', 'CV optimisé ATS',
       CASE WHEN t.verification_status = 'APPROVED' THEN 'APPROVED' ELSE 'PENDING' END,
       COALESCE(t.verified_at, t.created_at),
       CASE WHEN t.verification_status = 'APPROVED' THEN t.verified_at END,
       CASE WHEN t.verification_status = 'APPROVED' THEN t.verified_by_user_id END,
       t.created_at, t.updated_at
FROM trainers t
WHERE FIND_IN_SET('CV', REPLACE(COALESCE(t.domains, ''), ' ', '')) > 0
  AND NOT EXISTS (SELECT 1 FROM verification_specialties s WHERE s.trainer_id = t.id AND s.specialty_code = 'CV');

INSERT INTO verification_specialties
  (trainer_id, specialty_code, label, status, submitted_at, decided_at, decided_by_user_id, created_at, updated_at)
SELECT t.id, 'ENTRETIEN', 'Préparation aux entretiens',
       CASE WHEN t.verification_status = 'APPROVED' THEN 'APPROVED' ELSE 'PENDING' END,
       COALESCE(t.verified_at, t.created_at),
       CASE WHEN t.verification_status = 'APPROVED' THEN t.verified_at END,
       CASE WHEN t.verification_status = 'APPROVED' THEN t.verified_by_user_id END,
       t.created_at, t.updated_at
FROM trainers t
WHERE FIND_IN_SET('ENTRETIEN', REPLACE(COALESCE(t.domains, ''), ' ', '')) > 0
  AND NOT EXISTS (SELECT 1 FROM verification_specialties s WHERE s.trainer_id = t.id AND s.specialty_code = 'ENTRETIEN');

INSERT INTO verification_specialties
  (trainer_id, specialty_code, label, status, submitted_at, decided_at, decided_by_user_id, created_at, updated_at)
SELECT t.id, 'COMPLET', 'Accompagnement au premier emploi',
       CASE WHEN t.verification_status = 'APPROVED' THEN 'APPROVED' ELSE 'PENDING' END,
       COALESCE(t.verified_at, t.created_at),
       CASE WHEN t.verification_status = 'APPROVED' THEN t.verified_at END,
       CASE WHEN t.verification_status = 'APPROVED' THEN t.verified_by_user_id END,
       t.created_at, t.updated_at
FROM trainers t
WHERE FIND_IN_SET('COMPLET', REPLACE(COALESCE(t.domains, ''), ' ', '')) > 0
  AND NOT EXISTS (SELECT 1 FROM verification_specialties s WHERE s.trainer_id = t.id AND s.specialty_code = 'COMPLET');

INSERT INTO verification_specialties
  (trainer_id, specialty_code, label, status, submitted_at, decided_at, decided_by_user_id, created_at, updated_at)
SELECT t.id, 'LINKEDIN', 'Optimisation LinkedIn',
       CASE WHEN t.verification_status = 'APPROVED' THEN 'APPROVED' ELSE 'PENDING' END,
       COALESCE(t.verified_at, t.created_at),
       CASE WHEN t.verification_status = 'APPROVED' THEN t.verified_at END,
       CASE WHEN t.verification_status = 'APPROVED' THEN t.verified_by_user_id END,
       t.created_at, t.updated_at
FROM trainers t
WHERE FIND_IN_SET('LINKEDIN', REPLACE(COALESCE(t.domains, ''), ' ', '')) > 0
  AND NOT EXISTS (SELECT 1 FROM verification_specialties s WHERE s.trainer_id = t.id AND s.specialty_code = 'LINKEDIN');

-- Justificatifs déjà déposés : copiés dans le nouveau modèle sans déplacer ni supprimer les fichiers existants.
INSERT INTO verification_evidence
  (case_id, owner_user_id, kind, purpose, declared_label, storage_key, file_name, file_size, link_url, status, created_at, updated_at)
SELECT c.id, c.user_id, e.kind, 'EXPERT_PROFILE', e.label, e.storage_key, e.file_name, e.file_size, e.url,
       CASE
         WHEN c.status = 'APPROVED' THEN 'VALIDE'
         WHEN c.status IN ('PENDING', 'CHANGES_REQUESTED') THEN 'EN_COURS_DE_VERIFICATION'
         ELSE 'FOURNI'
       END,
       e.created_at, e.created_at
FROM expert_proofs e
JOIN trainers t ON t.id = e.trainer_id
JOIN verification_cases c ON c.user_id = t.user_id AND c.case_type = 'EXPERT'
WHERE NOT EXISTS (
  SELECT 1 FROM verification_evidence v
  WHERE v.case_id = c.id
    AND v.kind = e.kind
    AND COALESCE(v.storage_key, '') = COALESCE(e.storage_key, '')
    AND COALESCE(v.link_url, '') = COALESCE(e.url, '')
    AND v.created_at = e.created_at
);
