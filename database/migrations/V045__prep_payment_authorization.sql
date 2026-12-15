-- V045 : paiement expert en deux temps (autorisation puis capture).
-- Migration strictement additive : aucune table ni colonne existante n'est supprimée, renommée ou remise à zéro.
-- Cycle : UNPAID → AUTHORIZED (montant bloqué) → PAID (débité à l'acceptation de l'expert),
--         ou AUTHORIZED → RELEASED (refus de l'expert, annulation du candidat, expiration du délai).

ALTER TABLE prep_reservations
  ADD COLUMN IF NOT EXISTS authorized_at DATETIME(6) NULL,
  ADD COLUMN IF NOT EXISTS captured_at DATETIME(6) NULL,
  ADD COLUMN IF NOT EXISTS released_at DATETIME(6) NULL,
  ADD COLUMN IF NOT EXISTS release_reason VARCHAR(40) NULL,
  ADD COLUMN IF NOT EXISTS expert_requested_at DATETIME(6) NULL,
  ADD COLUMN IF NOT EXISTS card_last4 VARCHAR(4) NULL,
  ADD COLUMN IF NOT EXISTS card_brand VARCHAR(32) NULL;

-- Les paiements déjà « PAID » sous l'ancien modèle ont été débités immédiatement : on date leur capture.
UPDATE prep_reservations
   SET captured_at = COALESCE(captured_at, updated_at)
 WHERE payment_status = 'PAID'
   AND captured_at IS NULL;

-- Balayage du job de libération (statut + réponse expert + date de transmission).
CREATE INDEX IF NOT EXISTS idx_prep_res_auth_timeout
  ON prep_reservations (payment_status, trainer_accepted_at, expert_requested_at);
