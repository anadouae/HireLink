-- V046 : modes d'accompagnement des experts ramenés à ce qu'un créneau peut accueillir.
-- Migration de données seulement : aucune colonne ajoutée, supprimée ou renommée, aucun effacement de ligne.
-- « Téléphone » et « E-mail » ne sont plus proposés (ExpertService.DELIVERY = VISIO, PRESENTIEL) :
-- une séance se réserve en visio ou sur place. Les comptes et candidatures déjà enregistrés sont donc
-- ramenés au mode à distance « VISIO », et un expert qui ne proposait que l'un des deux modes retirés
-- garde au moins une façon d'accompagner.

-- 1. Retrait des deux codes supprimés (trainers.delivery_methods et expert_applications.delivery_methods).
UPDATE trainers
   SET delivery_methods = REPLACE(REPLACE(delivery_methods, 'TELEPHONE', ''), 'EMAIL', '')
 WHERE delivery_methods LIKE '%TELEPHONE%' OR delivery_methods LIKE '%EMAIL%';

UPDATE expert_applications
   SET delivery_methods = REPLACE(REPLACE(delivery_methods, 'TELEPHONE', ''), 'EMAIL', '')
 WHERE delivery_methods LIKE '%TELEPHONE%' OR delivery_methods LIKE '%EMAIL%';

-- 2. Virgules doubles et virgules en tête/queue laissées par le retrait.
UPDATE trainers
   SET delivery_methods = TRIM(BOTH ',' FROM REGEXP_REPLACE(delivery_methods, ',{2,}', ','))
 WHERE delivery_methods LIKE '%,,%' OR delivery_methods LIKE ',%' OR delivery_methods LIKE '%,';

UPDATE expert_applications
   SET delivery_methods = TRIM(BOTH ',' FROM REGEXP_REPLACE(delivery_methods, ',{2,}', ','))
 WHERE delivery_methods LIKE '%,,%' OR delivery_methods LIKE ',%' OR delivery_methods LIKE '%,';

-- 3. Un accompagnement reste proposable : le mode à distance devient le défaut des lignes vides.
UPDATE trainers
   SET delivery_methods = 'VISIO'
 WHERE delivery_methods IS NULL OR delivery_methods = '';

UPDATE expert_applications
   SET delivery_methods = 'VISIO'
 WHERE delivery_methods IS NULL OR delivery_methods = '';
