-- V040 : profil expert enrichi, règles d'approbation et créneaux par pack (2026-11-30).
-- (V039 est réservé ; les prochaines migrations commencent à V041.)
-- Idempotent : peut être rejoué sans effet (ADD COLUMN IF NOT EXISTS, MariaDB).

-- 1) Profil expert : centres d'intérêt, parcours professionnel, formations (texte brut, mise en forme sûre côté client).
ALTER TABLE trainers ADD COLUMN IF NOT EXISTS interests VARCHAR(500) NULL;
ALTER TABLE trainers ADD COLUMN IF NOT EXISTS experience_summary VARCHAR(2000) NULL;
ALTER TABLE trainers ADD COLUMN IF NOT EXISTS education VARCHAR(1000) NULL;

-- 2) Un nouvel expert attend la validation d'un administrateur (aucun expert existant n'est modifié).
ALTER TABLE trainers ALTER COLUMN verification_status SET DEFAULT 'PENDING';

-- 3) Créneau ponctuel réservé à un pack de l'expert (NULL = ouvert à tous ses packs ; les horaires de la semaine restent globaux).
ALTER TABLE expert_slots ADD COLUMN IF NOT EXISTS pack_id BIGINT NULL;
CREATE INDEX IF NOT EXISTS idx_expert_slot_pack ON expert_slots (pack_id);

-- 4) Packs : les lignes existantes de trainer_packs sont conservées et comptent comme des inscriptions de l'expert
--    (l'expert s'inscrit lui-même, l'admin peut seulement retirer ; maximum hirelink.experts.max-packs = 3).
