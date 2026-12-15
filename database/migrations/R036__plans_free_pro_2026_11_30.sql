-- R036 : retour arrière de V036. À lancer uniquement si V036 a été appliquée.
-- Restaure catalogue, formules des entreprises et règle du pack CV depuis les sauvegardes V036.
-- Les colonnes et la table ajoutées sont retirées en dernier (données de vues / mise en avant perdues).

UPDATE commercial_plans p JOIN commercial_plans_backup_v036 b ON b.id = p.id
   SET p.label = b.label, p.credits = b.credits, p.features = b.features,
       p.monthly_mad = b.monthly_mad, p.yearly_mad = b.yearly_mad;

UPDATE organizations o JOIN organizations_plan_backup_v036 b ON b.id = o.id
   SET o.plan_tier = b.plan_tier
 WHERE b.plan_tier = 'ENTREPRISE' AND o.plan_tier = 'PROFESSIONNEL';

UPDATE prep_packs p JOIN prep_packs_rule_backup_v036 b ON b.id = p.id
   SET p.included_rule = b.included_rule;

DROP TABLE IF EXISTS expert_proofs;
DROP TABLE IF EXISTS application_views;
ALTER TABLE organizations
    DROP COLUMN IF EXISTS sponsored_views_used,
    DROP COLUMN IF EXISTS sponsored_views_period;
DROP INDEX IF EXISTS idx_offer_first_published ON job_offers;
ALTER TABLE job_offers
    DROP COLUMN IF EXISTS first_published_at,
    DROP COLUMN IF EXISTS is_boosted,
    DROP COLUMN IF EXISTS view_count,
    DROP COLUMN IF EXISTS sponsored_impressions;

-- Les tables *_backup_v036 sont conservées volontairement ; les supprimer à la main une fois le retour validé.
