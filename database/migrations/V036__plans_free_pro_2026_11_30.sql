-- V036 (30/11/2026) : formules Gratuit / HireLink Pro (recruteur) et Gratuit / Pro (candidat).
-- Purement additif : aucune table ni colonne supprimée. Sauvegardes avant chaque UPDATE ; retour arrière : R036.
-- Réexécutable sans effet de bord (IF NOT EXISTS partout, sauvegardes créées une seule fois).

-- 1) Sauvegardes (créées seulement au premier passage).
CREATE TABLE IF NOT EXISTS commercial_plans_backup_v036 AS SELECT * FROM commercial_plans;
CREATE TABLE IF NOT EXISTS organizations_plan_backup_v036 AS SELECT id, plan_tier FROM organizations;
CREATE TABLE IF NOT EXISTS prep_packs_rule_backup_v036 AS SELECT id, code, included_plan, included_rule FROM prep_packs;

-- 1 bis) Formules : la colonne plan_tier accepte toutes les valeurs de PlanTier (élargissement seul, aucune valeur retirée ;
--        sans effet si la colonne est déjà en VARCHAR ou déjà complète).
SET @need = (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'organizations'
             AND COLUMN_NAME = 'plan_tier' AND DATA_TYPE = 'enum' AND COLUMN_TYPE NOT LIKE '%PROFESSIONNEL%GRATUIT%');
SET @sql = IF(@need > 0, 'ALTER TABLE organizations MODIFY plan_tier ENUM(''ESSENTIEL'',''PROFESSIONNEL'',''ENTREPRISE'',''GRATUIT'',''PERFORMANCE'',''ACCES'',''PREMIUM'') NOT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @need = (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
             AND COLUMN_NAME = 'plan_tier' AND DATA_TYPE = 'enum' AND COLUMN_TYPE NOT LIKE '%PROFESSIONNEL%GRATUIT%');
SET @sql = IF(@need > 0, 'ALTER TABLE users MODIFY plan_tier ENUM(''ESSENTIEL'',''PROFESSIONNEL'',''ENTREPRISE'',''GRATUIT'',''PERFORMANCE'',''ACCES'',''PREMIUM'') NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2) Offres : quota « publiées par mois », mise en avant, vues.
ALTER TABLE job_offers
    ADD COLUMN IF NOT EXISTS first_published_at DATETIME(6) NULL,
    ADD COLUMN IF NOT EXISTS is_boosted BIT(1) NOT NULL DEFAULT b'0',
    ADD COLUMN IF NOT EXISTS view_count BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS sponsored_impressions BIGINT NOT NULL DEFAULT 0;
-- Les offres déjà publiées comptent pour leur mois de création (elles ne consomment pas le quota du mois en cours).
UPDATE job_offers SET first_published_at = created_at WHERE published = b'1' AND first_published_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_offer_first_published ON job_offers (organization_id, first_published_at);

-- 3) Entreprises : stock mensuel de vues sponsorisées (HireLink Pro).
ALTER TABLE organizations
    ADD COLUMN IF NOT EXISTS sponsored_views_used INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS sponsored_views_period VARCHAR(7) NULL;

-- 4) « Qui a vu mes candidatures » : journal des ouvertures de dossier par les recruteurs.
CREATE TABLE IF NOT EXISTS application_views (
  id BIGINT NOT NULL AUTO_INCREMENT,
  application_id BIGINT NOT NULL,
  viewer_user_id BIGINT NOT NULL,
  viewer_name VARCHAR(200) NULL,
  organization_name VARCHAR(200) NULL,
  viewed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_app_views_app (application_id),
  KEY idx_app_views_viewer (application_id, viewer_user_id, viewed_at),
  CONSTRAINT fk_app_views_application FOREIGN KEY (application_id) REFERENCES applications (id) ON DELETE CASCADE,
  CONSTRAINT fk_app_views_viewer FOREIGN KEY (viewer_user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 4 bis) Justificatifs des experts (diplômes, certifications, références, portfolio) revus par l'administration.
CREATE TABLE IF NOT EXISTS expert_proofs (
  id BIGINT NOT NULL AUTO_INCREMENT,
  trainer_id BIGINT NOT NULL,
  kind VARCHAR(20) NOT NULL,
  label VARCHAR(160) NOT NULL,
  url VARCHAR(500) NULL,
  storage_key VARCHAR(255) NULL,
  file_name VARCHAR(200) NULL,
  file_size INT NOT NULL DEFAULT 0,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_expert_proof_trainer (trainer_id),
  CONSTRAINT fk_expert_proof_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 5) Catalogue : libellés, crédits et descriptions (les prix restent ceux de la base ; modifiables dans l'admin).
UPDATE commercial_plans SET label = 'Gratuit', credits = 5, features = CONCAT_WS(CHAR(10),
    'On vous offre 20 offres publiées chaque mois',
    'Vous recevez les candidatures de tous les profils, sans limite',
    'Vous voyez le nombre de vues et de candidats de chaque offre',
    'Votre logo et le nom de votre entreprise s''affichent sur vos offres',
    'Vous planifiez vos entretiens : date, type et horaire',
    'On vous offre 5 crédits IA par mois : offre assistée, résumé de CV, aide au message de refus')
WHERE code = 'ESSENTIEL';

UPDATE commercial_plans SET label = 'HireLink Pro', credits = 400, features = CONCAT_WS(CHAR(10),
    'Offres publiées illimitées',
    'Score de compatibilité sur chaque candidature, avec filtre et tri par pourcentage (80 % et plus par défaut)',
    '2000 vues sponsorisées par mois : vos offres « mises en avant » en tête des recherches pertinentes',
    '5 crédits IA par semaine + 400 crédits bonus par mois',
    '1 crédit = un résumé de CV, une offre assistée ou une aide au message de refus')
WHERE code = 'PROFESSIONNEL';

-- Ancienne formule Entreprise : n'est plus proposée (gardée pour l'historique des factures).
UPDATE commercial_plans SET label = 'HireLink Pro', credits = 400,
    features = (SELECT f FROM (SELECT features AS f FROM commercial_plans WHERE code = 'PROFESSIONNEL') x)
WHERE code = 'ENTREPRISE';

UPDATE commercial_plans SET label = 'Gratuit', credits = 5, features = CONCAT_WS(CHAR(10),
    'Vous cherchez parmi toutes les offres HireLink et du Web',
    'Vous postulez gratuitement, sans limite de candidatures',
    'Vous suivez chaque candidature étape par étape, entretiens compris',
    'Votre CV remplit votre profil en un clic',
    'On vous offre 5 crédits IA renouvelés tous les 30 jours')
WHERE code = 'GRATUIT';

UPDATE commercial_plans SET label = 'Pro', credits = 500, features = CONCAT_WS(CHAR(10),
    'Alerte instantanée dès qu''une offre correspondant à votre profil est publiée',
    'Score de compatibilité et offres qui vous correspondent',
    'Badge « Pro » visible par les recruteurs sur vos candidatures',
    'Qui a vu mes candidatures : les recruteurs qui ont ouvert votre dossier, et quand',
    '1 pack CV offert après 3 mois d''abonnement consécutifs',
    '500 crédits IA par mois')
WHERE code = 'PERFORMANCE';

-- 6) Entreprises sur l'ancienne formule Entreprise -> HireLink Pro (échéance et membres conservés).
UPDATE organizations SET plan_tier = 'PROFESSIONNEL' WHERE plan_tier = 'ENTREPRISE';

-- 7) Pack CV inclus dans le Pro candidat : offert après 3 mois consécutifs (le pack, son prix et son contenu ne changent pas).
UPDATE prep_packs SET included_rule = 'AFTER_3_MONTHS' WHERE code = 'CV' AND included_plan = 'PERFORMANCE';
