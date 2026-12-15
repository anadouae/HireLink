-- Checklist de vérification d'un expert : l'administration coche chaque point contrôlé avant de valider.
-- Les trois points sont obligatoires pour accorder la validation (contrôle aussi côté serveur).
ALTER TABLE trainers
    ADD COLUMN verify_identity      TINYINT(1) NOT NULL DEFAULT 0 AFTER verified_by_user_id,
    ADD COLUMN verify_qualification TINYINT(1) NOT NULL DEFAULT 0 AFTER verify_identity,
    ADD COLUMN verify_experience    TINYINT(1) NOT NULL DEFAULT 0 AFTER verify_qualification,
    ADD COLUMN verify_checklist_at  DATETIME(6) NULL AFTER verify_experience;

-- Les experts déjà validés avant cette version ont été vérifiés par l'équipe : la checklist est réputée faite.
UPDATE trainers
   SET verify_identity = 1, verify_qualification = 1, verify_experience = 1, verify_checklist_at = verified_at
 WHERE verification_status = 'APPROVED';
