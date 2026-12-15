-- V042 : questions de candidature propres à une offre, et réponses du candidat (2026-11-30).
-- Ce n\'est pas le pipeline (étapes). Questions + choix saisis par le recruteur, réponses au moment de postuler.
-- Idempotent : CREATE TABLE IF NOT EXISTS. Aucune donnée existante n\'est modifiée.
-- (V039 est réservé.)

CREATE TABLE IF NOT EXISTS offer_application_questions (
  id BIGINT NOT NULL AUTO_INCREMENT,
  job_offer_id BIGINT NOT NULL,
  question VARCHAR(200) NOT NULL,
  position_index INT NOT NULL,
  choices_json TEXT NOT NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_oaq_offer (job_offer_id),
  KEY idx_oaq_offer_pos (job_offer_id, position_index),
  CONSTRAINT fk_oaq_offer FOREIGN KEY (job_offer_id) REFERENCES job_offers (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS application_question_answers (
  id BIGINT NOT NULL AUTO_INCREMENT,
  application_id BIGINT NOT NULL,
  question_id BIGINT NULL,
  question_text VARCHAR(200) NOT NULL,
  choice_text VARCHAR(200) NOT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_aqa_app (application_id),
  KEY idx_aqa_question (question_id),
  CONSTRAINT fk_aqa_app FOREIGN KEY (application_id) REFERENCES applications (id) ON DELETE CASCADE,
  CONSTRAINT fk_aqa_question FOREIGN KEY (question_id) REFERENCES offer_application_questions (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Interrupteur « Demander ses prétentions au candidat ».
-- DEFAULT 1 : les offres déjà en base gardent le champ visible (comportement actuel).
-- Les nouvelles offres envoient la valeur choisie dans l'assistant (règle + surcharge manuelle).
ALTER TABLE job_offers ADD COLUMN IF NOT EXISTS ask_salary_expectation TINYINT(1) NOT NULL DEFAULT 1;
