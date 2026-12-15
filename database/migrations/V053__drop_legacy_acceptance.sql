-- L'acceptation à 48 h est supprimée : la séance est confirmée et débitée au paiement.
-- Ces deux colonnes et leur index ne sont plus ni lus ni écrits par le code.
ALTER TABLE prep_reservations DROP INDEX IF EXISTS idx_prep_res_auth_timeout;
ALTER TABLE prep_reservations
  DROP COLUMN IF EXISTS trainer_accepted_at,
  DROP COLUMN IF EXISTS expert_requested_at;
