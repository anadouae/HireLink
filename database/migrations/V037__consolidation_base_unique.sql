-- V037 (30/11/2026) : consolidation de la base unique hirelink.
-- Fusionne les anciens signalements d'offres (offer_reports, plus aucun usage dans le code)
-- dans content_reports (file unique actuelle), puis supprime offer_reports.
-- Supprime external_job_boards (0 ligne, entite Java retiree ; plus aucune reference dans le code).
-- Reexecutable : fusion uniquement si offer_reports existe encore ; DROP IF EXISTS ensuite.
-- Les comparaisons de cles utilisent COLLATE utf8mb4_unicode_ci (evite ERROR 1267).
-- Ne touche pas aux tables de sauvegarde V036 (commercial_plans_backup_v036, etc.),
-- conservees pour un eventuel retour arriere R036.

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_offer_reports = (
  SELECT COUNT(*) FROM information_schema.TABLES
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'offer_reports' AND TABLE_TYPE = 'BASE TABLE'
);

SET @merge_sql = IF(@has_offer_reports > 0,
  'INSERT INTO content_reports (target_type, target_key, target_label, reservation_id, reporter_id, reason, description, status, admin_note, action_taken, created_at, updated_at, resolved_at)
   SELECT
     ''OFFRE'',
     CAST(r.job_offer_id AS CHAR) COLLATE utf8mb4_unicode_ci,
     LEFT(IFNULL(o.title, CONCAT(''Offre #'', r.job_offer_id)), 200),
     NULL,
     r.reporter_user_id,
     CASE
       WHEN r.reason IS NULL OR r.reason = '''' THEN ''AUTRE''
       WHEN CHAR_LENGTH(r.reason) <= 40 AND r.reason REGEXP ''^[A-Z0-9_]+$'' THEN r.reason
       ELSE ''AUTRE''
     END,
     LEFT(IFNULL(NULLIF(r.reason, ''''), ''Signalement d''''offre (historique)''), 1000),
     CASE
       WHEN r.status IN (''ECARTE'', ''REJETE'', ''REJECTED'') THEN ''REJETE''
       WHEN r.status IN (''TRAITE'', ''RESOLU'', ''RESOLVED'', ''CLOSED'') THEN ''TRAITE''
       ELSE ''NOUVEAU''
     END,
     CASE
       WHEN r.handled_by_email IS NULL OR r.handled_by_email = '''' THEN NULL
       ELSE CONCAT(''Historique offer_reports : traite par '', r.handled_by_email)
     END,
     NULL,
     r.created_at,
     r.resolved_at,
     r.resolved_at
   FROM offer_reports r
   LEFT JOIN job_offers o ON o.id = r.job_offer_id
   INNER JOIN users u ON u.id = r.reporter_user_id
   WHERE NOT EXISTS (
     SELECT 1 FROM content_reports c
     WHERE c.target_type = ''OFFRE''
       AND c.target_key = CAST(r.job_offer_id AS CHAR) COLLATE utf8mb4_unicode_ci
       AND c.reporter_id = r.reporter_user_id
       AND c.created_at = r.created_at
   )',
  'SELECT 1');

PREPARE stmt FROM @merge_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

DROP TABLE IF EXISTS offer_reports;
DROP TABLE IF EXISTS external_job_boards;

-- Reprise des 5 signalements historiques si la premiere execution a échoué avant la fusion
-- (ERROR 1267) puis a quand même exécuté le DROP. Idempotent via NOT EXISTS.
INSERT INTO content_reports (target_type, target_key, target_label, reservation_id, reporter_id, reason, description, status, admin_note, action_taken, created_at, updated_at, resolved_at)
SELECT 'OFFRE', '1', LEFT(IFNULL((SELECT title FROM job_offers WHERE id=1), 'Offre #1'), 200), NULL, 10,
       'FAKE_JOB', 'FAKE_JOB', 'NOUVEAU', NULL, NULL,
       '2026-10-12 21:16:57.000000', NULL, NULL
FROM DUAL
WHERE EXISTS (SELECT 1 FROM users WHERE id=10)
  AND NOT EXISTS (SELECT 1 FROM content_reports c WHERE c.target_type='OFFRE' AND c.target_key='1' AND c.reporter_id=10 AND c.created_at='2026-10-12 21:16:57.000000');

INSERT INTO content_reports (target_type, target_key, target_label, reservation_id, reporter_id, reason, description, status, admin_note, action_taken, created_at, updated_at, resolved_at)
SELECT 'OFFRE', '88', LEFT(IFNULL((SELECT title FROM job_offers WHERE id=88), 'Offre #88'), 200), NULL, 85,
       'AUTRE', 'Description trop vague : aucune information sur les missions ni sur la rémunération.', 'REJETE',
       'Historique offer_reports : traite par admin@hirelink.ma', NULL,
       '2026-10-28 09:42:26.000000', '2026-11-15 15:32:24.000000', '2026-11-15 15:32:24.000000'
FROM DUAL
WHERE EXISTS (SELECT 1 FROM users WHERE id=85)
  AND NOT EXISTS (SELECT 1 FROM content_reports c WHERE c.target_type='OFFRE' AND c.target_key='88' AND c.reporter_id=85 AND c.created_at='2026-10-28 09:42:26.000000');

INSERT INTO content_reports (target_type, target_key, target_label, reservation_id, reporter_id, reason, description, status, admin_note, action_taken, created_at, updated_at, resolved_at)
SELECT 'OFFRE', '88', LEFT(IFNULL((SELECT title FROM job_offers WHERE id=88), 'Offre #88'), 200), NULL, 72,
       'AUTRE', 'Aucun détail sur l''entreprise ni sur les compétences attendues, l''offre semble douteuse.', 'REJETE',
       'Historique offer_reports : traite par admin@hirelink.ma', NULL,
       '2026-10-28 09:42:26.000000', '2026-11-15 15:32:24.000000', '2026-11-15 15:32:24.000000'
FROM DUAL
WHERE EXISTS (SELECT 1 FROM users WHERE id=72)
  AND NOT EXISTS (SELECT 1 FROM content_reports c WHERE c.target_type='OFFRE' AND c.target_key='88' AND c.reporter_id=72 AND c.created_at='2026-10-28 09:42:26.000000');

INSERT INTO content_reports (target_type, target_key, target_label, reservation_id, reporter_id, reason, description, status, admin_note, action_taken, created_at, updated_at, resolved_at)
SELECT 'OFFRE', '88', LEFT(IFNULL((SELECT title FROM job_offers WHERE id=88), 'Offre #88'), 200), NULL, 80,
       'AUTRE', 'Annonce peu précise, impossible de savoir à quoi s''attendre pour ce poste.', 'REJETE',
       'Historique offer_reports : traite par admin@hirelink.ma', NULL,
       '2026-10-28 09:42:26.000000', '2026-11-15 15:32:24.000000', '2026-11-15 15:32:24.000000'
FROM DUAL
WHERE EXISTS (SELECT 1 FROM users WHERE id=80)
  AND NOT EXISTS (SELECT 1 FROM content_reports c WHERE c.target_type='OFFRE' AND c.target_key='88' AND c.reporter_id=80 AND c.created_at='2026-10-28 09:42:26.000000');

INSERT INTO content_reports (target_type, target_key, target_label, reservation_id, reporter_id, reason, description, status, admin_note, action_taken, created_at, updated_at, resolved_at)
SELECT 'OFFRE', '79', LEFT(IFNULL((SELECT title FROM job_offers WHERE id=79), 'Offre #79'), 200), NULL, 10,
       'AUTRE', 'Vérification du parcours de signalement (test interne) : le motif doit arriver tel quel dans la file de modération.', 'NOUVEAU',
       NULL, NULL,
       '2026-11-09 12:43:06.000000', NULL, NULL
FROM DUAL
WHERE EXISTS (SELECT 1 FROM users WHERE id=10)
  AND NOT EXISTS (SELECT 1 FROM content_reports c WHERE c.target_type='OFFRE' AND c.target_key='79' AND c.reporter_id=10 AND c.created_at='2026-11-09 12:43:06.000000');
