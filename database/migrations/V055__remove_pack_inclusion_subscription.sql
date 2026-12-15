-- 14/12/2026 : fin de l'inclusion d'un pack dans l'abonnement Pro candidat.
-- Les packs sont tous ponctuels et payants ; seuls les créneaux et les prix changent, aucune table n'est supprimée.
-- Réexécutable sans effet de bord.

-- 1. Aucun pack n'est plus rattaché à une formule d'abonnement.
UPDATE prep_packs
SET included_plan = NULL, included_rule = NULL
WHERE included_plan IS NOT NULL OR included_rule IS NOT NULL;

-- 2. Retire la ligne « pack CV offert » des formules encore semées avec cette promesse.
UPDATE commercial_plans
SET features = TRIM(BOTH '\n' FROM REPLACE(
        REPLACE(features, '1 pack CV offert après 3 mois d''abonnement consécutifs\n', ''),
        '\n1 pack CV offert après 3 mois d''abonnement consécutifs', ''))
WHERE features LIKE '%pack CV offert%';

-- 3. Neutralise les demandes gratuites issues d'un crédit d'abonnement (aucun montant encaissé) :
--    la demande est annulée, le lien vers le crédit est retiré, la ligne et le crédit sont conservés.
UPDATE prep_reservations r
JOIN plan_pack_credits c ON c.reservation_id = r.id
SET r.status = 'CANCELLED',
    r.plan_credit_id = NULL,
    c.reservation_id = NULL
WHERE r.payment_status IN ('UNPAID', 'FAILED')
  AND r.status NOT IN ('CANCELLED', 'COMPLETED');

-- 4. L'engagement expert conditionne la visibilité côté candidats : les experts déjà visibles
--    (publiés, approuvés, actifs) sont considérés comme l'ayant accepté.
UPDATE trainers
SET commitment_accepted = 1,
    commitment_accepted_at = COALESCE(commitment_accepted_at, NOW())
WHERE commitment_accepted = 0
  AND active = 1
  AND published = 1
  AND verification_status = 'APPROVED'
  AND status <> 'INACTIVE'
  AND suspended = 0;
