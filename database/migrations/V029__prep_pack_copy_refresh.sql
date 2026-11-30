-- V029 : textes des packs d'accompagnement (UTF-8).
-- Ne modifie pas les montants déjà enregistrés sur les réservations.
-- Codes inchangés : CV, LINKEDIN, COMPLET.

UPDATE prep_packs
SET label = 'CV qui retient l''attention',
    description = 'Un CV clair, prêt pour les recruteurs au Maroc : relecture, structure et formulations soignées.',
    content_summary = 'Relecture professionnelle · 1 révision incluse · retour sous 72 h · contrôle ATS · modèle adapté au marché marocain · PDF final',
    price_ttc_mad = 299,
    updated_at = CURRENT_TIMESTAMP(6)
WHERE code = 'CV';

UPDATE prep_packs
SET label = 'Profil LinkedIn qui se démarque',
    description = 'Un profil cohérent avec votre CV : titre, accroche et expériences qui donnent envie de cliquer.',
    content_summary = 'Titre et accroche · 3 expériences réécrites · 8 à 12 compétences · conseils photo et bannière · 1 révision · livraison sous 5 jours',
    price_ttc_mad = 249,
    updated_at = CURRENT_TIMESTAMP(6)
WHERE code = 'LINKEDIN';

UPDATE prep_packs
SET label = 'Pack départ carrière',
    description = 'CV, LinkedIn et un entretien blanc, pour viser le premier poste, avec un formateur dédié.',
    content_summary = 'CV et profil LinkedIn inclus · entretien blanc de 45 min · fiche de retravail · suivi J+7 · une reprise si insatisfait',
    price_ttc_mad = 549,
    updated_at = CURRENT_TIMESTAMP(6)
WHERE code = 'COMPLET';
