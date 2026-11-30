-- V035 : inscription directe des experts (rôle FORMATEUR existant) avec vérification par l'équipe,
-- part de l'expert réglable par pack (85 % par défaut) et avis des candidats après une séance terminée.
-- Les experts déjà présents sont considérés comme vérifiés. Aucune table supprimée. Ajoute aussi le profil public
-- détaillé, les réponses aux avis et le calendrier de l'expert.

ALTER TABLE trainers
    ADD COLUMN verification_status VARCHAR(16) NOT NULL DEFAULT 'APPROVED' AFTER published,
    ADD COLUMN verification_note VARCHAR(1000) NULL AFTER verification_status,
    ADD COLUMN verified_at DATETIME(6) NULL AFTER verification_note,
    ADD COLUMN verified_by_user_id BIGINT NULL AFTER verified_at,
    ADD INDEX idx_trainers_verification (verification_status),
    ADD CONSTRAINT fk_trainers_verifier FOREIGN KEY (verified_by_user_id) REFERENCES users (id) ON DELETE SET NULL;

ALTER TABLE prep_packs
    ADD COLUMN expert_share_pct INT NOT NULL DEFAULT 85 AFTER currency;

CREATE TABLE expert_ratings (
  id BIGINT NOT NULL AUTO_INCREMENT,
  reservation_id BIGINT NOT NULL,
  trainer_id BIGINT NOT NULL,
  candidate_user_id BIGINT NOT NULL,
  stars INT NOT NULL,
  comment VARCHAR(1000) NULL,
  hidden TINYINT(1) NOT NULL DEFAULT 0,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_expert_rating_res (reservation_id),
  KEY idx_expert_rating_trainer (trainer_id, hidden),
  CONSTRAINT fk_expert_rating_res FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id) ON DELETE CASCADE,
  CONSTRAINT fk_expert_rating_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE,
  CONSTRAINT fk_expert_rating_candidate FOREIGN KEY (candidate_user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT chk_expert_rating_stars CHECK (stars BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Profil public de l'expert : titre, secteur principal et secondaires (liste de référence ExpertService.SECTORS),
-- années d'expérience, langues (« fr:C2,en:B2 ») et certifications (une par ligne).
ALTER TABLE trainers
    ADD COLUMN headline VARCHAR(160) NULL AFTER bio,
    ADD COLUMN main_sector VARCHAR(32) NULL AFTER headline,
    ADD COLUMN secondary_sectors VARCHAR(255) NULL AFTER main_sector,
    ADD COLUMN years_experience INT NULL AFTER secondary_sectors,
    ADD COLUMN languages VARCHAR(500) NULL AFTER years_experience,
    ADD COLUMN certifications VARCHAR(2000) NULL AFTER languages,
    ADD INDEX idx_trainers_main_sector (main_sector);

CREATE TABLE expert_skills (
  id BIGINT NOT NULL AUTO_INCREMENT,
  trainer_id BIGINT NOT NULL,
  name VARCHAR(80) NOT NULL,
  category VARCHAR(40) NOT NULL,
  level INT NOT NULL,
  sort_order INT NOT NULL,
  PRIMARY KEY (id),
  KEY idx_expert_skill_trainer (trainer_id, sort_order),
  CONSTRAINT fk_expert_skill_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE,
  CONSTRAINT chk_expert_skill_level CHECK (level BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Réponse publique facultative de l'expert à un avis.
ALTER TABLE expert_ratings
    ADD COLUMN expert_reply VARCHAR(1000) NULL AFTER hidden,
    ADD COLUMN replied_at DATETIME(6) NULL AFTER expert_reply;

-- Calendrier : horaires récurrents de la semaine (heure du Maroc) et journées fermées.
CREATE TABLE expert_weekly_hours (
  id BIGINT NOT NULL AUTO_INCREMENT,
  trainer_id BIGINT NOT NULL,
  day_of_week INT NOT NULL,
  start_minute INT NOT NULL,
  end_minute INT NOT NULL,
  slot_minutes INT NOT NULL DEFAULT 60,
  PRIMARY KEY (id),
  KEY idx_expert_weekly_trainer (trainer_id, day_of_week),
  CONSTRAINT fk_expert_weekly_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE,
  CONSTRAINT chk_expert_weekly_day CHECK (day_of_week BETWEEN 1 AND 7),
  CONSTRAINT chk_expert_weekly_range CHECK (start_minute >= 0 AND end_minute <= 1440 AND end_minute > start_minute)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE expert_blocked_days (
  id BIGINT NOT NULL AUTO_INCREMENT,
  trainer_id BIGINT NOT NULL,
  day DATE NOT NULL,
  note VARCHAR(120) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_expert_blocked_day (trainer_id, day),
  CONSTRAINT fk_expert_blocked_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Créneaux : origine (MANUAL = ponctuel publié, WEEKLY = créé à la réservation depuis les horaires)
-- et un seul créneau par expert et par heure de début (verrou contre la double réservation).
ALTER TABLE expert_slots
    ADD COLUMN source VARCHAR(16) NOT NULL DEFAULT 'MANUAL' AFTER ends_at,
    ADD UNIQUE KEY uk_expert_slot_start (trainer_id, starts_at);

-- Lien de visioconférence personnel de l'expert : toutes les séances se tiennent en visioconférence.
ALTER TABLE trainers
    ADD COLUMN visio_link VARCHAR(300) NULL AFTER certifications;
UPDATE trainers SET delivery_methods = 'VISIO' WHERE delivery_methods IS NULL OR delivery_methods <> 'VISIO';

-- Packs en plusieurs séances : nombre, durée par défaut, fenêtre, programme, documents, options.
ALTER TABLE prep_packs
    ADD COLUMN session_count INT NOT NULL DEFAULT 1 AFTER expert_share_pct,
    ADD COLUMN session_minutes INT NOT NULL DEFAULT 60 AFTER session_count,
    ADD COLUMN duration_weeks INT NOT NULL DEFAULT 2 AFTER session_minutes,
    ADD COLUMN session_plan VARCHAR(3000) NULL AFTER duration_weeks,
    ADD COLUMN included_documents VARCHAR(2000) NULL AFTER session_plan,
    ADD COLUMN direct_contact TINYINT(1) NOT NULL DEFAULT 0 AFTER included_documents,
    ADD COLUMN contact_response_hours INT NULL AFTER direct_contact,
    ADD COLUMN max_target_offers INT NOT NULL DEFAULT 1 AFTER contact_response_hours,
    ADD COLUMN included_plan VARCHAR(32) NULL AFTER max_target_offers,
    ADD COLUMN included_rule VARCHAR(20) NULL AFTER included_plan;

UPDATE prep_packs SET
    label = 'CV ciblé pour chaque offre',
    description = 'Un CV construit pour chaque offre visée, pas un modèle générique. Séances en visioconférence.',
    content_summary = '3 séances de 45 min en visioconférence sur 2 semaines · Diagnostic du CV et analyse de l''offre visée · Réécriture ciblée : structure, rubriques, mots-clés, réalisations · Relecture finale et méthode pour adapter soi-même son CV aux prochaines offres · Retour écrit après chaque séance dans la messagerie',
    price_ttc_mad = 299, session_count = 3, session_minutes = 45, duration_weeks = 2,
    session_plan = CONCAT('45|Diagnostic du CV et analyse de l''offre visée', CHAR(10),
                          '45|Réécriture ciblée : structure, rubriques, mots-clés, réalisations', CHAR(10),
                          '45|Relecture finale et méthode pour adapter soi-même son CV aux prochaines offres'),
    included_documents = 'Guide « construire un CV pour une offre donnée » · CV final adapté à l''offre',
    direct_contact = 0, contact_response_hours = NULL, max_target_offers = 1,
    included_plan = 'PERFORMANCE', included_rule = 'YEARLY'
WHERE code = 'CV';

UPDATE prep_packs SET
    label = 'Réussir ses entretiens',
    description = 'Réussir ses entretiens avec excellence : méthode, questions rares du poste et entretien blanc. Séances en visioconférence.',
    content_summary = '3 séances de 60 min en visioconférence sur 3 semaines · Méthode de préparation, pitch et analyse de l''offre · Travail sur un document exclusif de questions rares et spécifiques au poste et au secteur, non diffusées sur les réseaux sociaux ni sur internet · Entretien blanc mené comme un vrai recrutement, suivi d''un débriefing · Retour écrit après chaque séance dans la messagerie',
    price_ttc_mad = 249, session_count = 3, session_minutes = 60, duration_weeks = 3,
    session_plan = CONCAT('60|Méthode de préparation, pitch et analyse de l''offre', CHAR(10),
                          '60|Document exclusif de questions rares et spécifiques au poste et au secteur', CHAR(10),
                          '60|Entretien blanc mené comme un vrai recrutement et débriefing'),
    included_documents = 'Document exclusif de questions rares par secteur (réservé aux détenteurs du pack) · Grille d''auto-évaluation',
    direct_contact = 0, contact_response_hours = NULL, max_target_offers = 1,
    included_plan = NULL, included_rule = NULL
WHERE code = 'ENTRETIEN';

UPDATE prep_packs SET
    label = 'Accompagnement complet',
    description = 'Pack premier emploi : CV et entretiens pour jusqu''à trois offres visées, avec contact direct avec l''expert pendant 4 semaines. Séances en visioconférence.',
    content_summary = '5 séances en visioconférence sur 4 semaines · 2 séances CV de 45 min · 2 séances entretien de 60 min : méthode, pitch, questions rares, puis entretien blanc · 1 séance finale de 90 min : entretien blanc sur l''offre, bilan CV et réponses, plan d''action · Préparation de jusqu''à 3 offres visées · Techniques pour adapter soi-même son CV et son approche d''entretien à toute offre · Contact direct avec l''expert pendant tout l''accompagnement (réponse sous 48 h ouvrées)',
    price_ttc_mad = 549, session_count = 5, session_minutes = 60, duration_weeks = 4,
    session_plan = CONCAT('45|CV : diagnostic et analyse des offres visées', CHAR(10),
                          '45|CV : réécriture ciblée et méthode d''adaptation', CHAR(10),
                          '60|Entretien : méthode, pitch et questions rares', CHAR(10),
                          '60|Entretien blanc et débriefing', CHAR(10),
                          '90|Séance finale : entretien blanc sur l''offre, bilan CV et réponses, plan d''action'),
    included_documents = 'Guide « construire un CV pour une offre donnée » · CV final adapté · Document exclusif de questions rares par secteur · Grille d''auto-évaluation · Document « méthode d''adaptation » à toute offre · Bilan écrit final',
    direct_contact = 1, contact_response_hours = 48, max_target_offers = 3,
    included_plan = NULL, included_rule = NULL
WHERE code = 'COMPLET';

-- Réservation = accompagnement de N séances ; crédit d'abonnement éventuel (pack inclus).
ALTER TABLE prep_reservations
    ADD COLUMN sessions_done INT NOT NULL DEFAULT 0 AFTER scheduled_at,
    ADD COLUMN plan_credit_id BIGINT NULL AFTER sessions_done;
UPDATE prep_reservations SET sessions_done = 1 WHERE status = 'COMPLETED';

-- Créneaux : numéro de séance et lien de visioconférence ; une réservation tient plusieurs créneaux (un par séance).
ALTER TABLE expert_slots
    ADD COLUMN session_no INT NULL AFTER reservation_id,
    ADD COLUMN meeting_url VARCHAR(300) NULL AFTER session_no,
    ADD UNIQUE KEY uk_expert_slot_session (reservation_id, session_no);
UPDATE expert_slots SET session_no = 1 WHERE reservation_id IS NOT NULL;
ALTER TABLE expert_slots DROP INDEX uk_expert_slot_reservation;

-- Pièces jointes privées de la messagerie de réservation (documents du pack).
ALTER TABLE prep_messages
    ADD COLUMN attachment_storage VARCHAR(200) NULL,
    ADD COLUMN attachment_name VARCHAR(160) NULL,
    ADD COLUMN attachment_size INT NULL;

-- Offres visées rattachées à une réservation (1, ou 3 pour l'accompagnement complet).
CREATE TABLE prep_target_offers (
  id BIGINT NOT NULL AUTO_INCREMENT,
  reservation_id BIGINT NOT NULL,
  job_offer_id BIGINT NULL,
  catalog_ref VARCHAR(120) NULL,
  title VARCHAR(200) NOT NULL,
  company VARCHAR(160) NULL,
  url VARCHAR(500) NULL,
  details VARCHAR(4000) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_prep_target_res (reservation_id),
  CONSTRAINT fk_prep_target_res FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Signalements unifiés : expert (après une réservation payée) et offre d'emploi (HireLink ou catalogue).
CREATE TABLE content_reports (
  id BIGINT NOT NULL AUTO_INCREMENT,
  target_type VARCHAR(12) NOT NULL,
  target_key VARCHAR(64) NOT NULL,
  target_label VARCHAR(200) NULL,
  reservation_id BIGINT NULL,
  reporter_id BIGINT NOT NULL,
  reason VARCHAR(40) NOT NULL,
  description VARCHAR(1000) NOT NULL,
  status VARCHAR(12) NOT NULL DEFAULT 'NOUVEAU',
  admin_note VARCHAR(2000) NULL,
  action_taken VARCHAR(120) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NULL,
  resolved_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  KEY idx_content_reports_status (status, created_at),
  KEY idx_content_reports_target (target_type, target_key),
  CONSTRAINT fk_content_reports_reporter FOREIGN KEY (reporter_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT fk_content_reports_res FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Pack inclus dans un abonnement : un crédit par période, sans report ni valeur monétaire.
CREATE TABLE plan_pack_credits (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  pack_id BIGINT NOT NULL,
  plan_code VARCHAR(32) NOT NULL,
  source_invoice_id BIGINT NULL,
  period_start DATETIME(6) NOT NULL,
  period_end DATETIME(6) NOT NULL,
  reservation_id BIGINT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_plan_pack_credits_user (user_id, pack_id),
  CONSTRAINT fk_plan_pack_credit_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT fk_plan_pack_credit_pack FOREIGN KEY (pack_id) REFERENCES prep_packs (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Formules : Performance à 49 MAD / mois (490 MAD / an, règle des 10 mois) avec un pack CV inclus pour l'abonnement annuel ;
-- Essentiel aligné sur la limite appliquée (3 offres actives) ; mention de paiement neutre.
UPDATE commercial_plans SET monthly_mad = 49, yearly_mad = 490,
    features = CONCAT('40 crédits IA / mois', CHAR(10), 'Services IA avancés', CHAR(10), 'Sans plafond de candidatures', CHAR(10),
                      '1 pack CV avec expert inclus (abonnement annuel)')
WHERE code = 'PERFORMANCE';
UPDATE commercial_plans SET features = REPLACE(features, '5 offres actives', '3 offres actives') WHERE code = 'ESSENTIEL';
UPDATE commercial_plans SET features = REPLACE(features, 'Paiement simulé TTC', 'Paiement TTC')
WHERE code IN ('PROFESSIONNEL', 'ENTREPRISE');
