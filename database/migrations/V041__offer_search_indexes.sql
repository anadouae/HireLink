-- V041 — Recherche d'offres : index adaptés aux requêtes réelles (MariaDB 10.4, InnoDB).
-- Uniquement des index : aucune colonne ni donnée modifiée (Hibernate ddl-auto=validate inchangé).
-- La recherche candidat interroge la projection catalog_listings (offres HireLink + offres importées),
-- pas job_offers directement : c'est là que portent l'index plein texte et les index de tri.

-- 1) Mots-clés : index plein texte sur search_blob (titre, entreprise, lieu, compétences, contrat,
--    description, secteur ; forme brute + forme sans accents). Préfiltre MATCH ... AGAINST (... IN BOOLEAN MODE)
--    avant le classement fin en mémoire (fautes de frappe, synonymes, pondération).
ALTER TABLE catalog_listings ADD FULLTEXT INDEX IF NOT EXISTS ft_catalog_search (search_blob);

-- 2) Parcours sans mot-clé : onglets « Publiées sur HireLink / Offres externes » + tri date stable.
CREATE INDEX IF NOT EXISTS idx_catalog_origin_sort ON catalog_listings (origin, sort_at, id);

-- 3) Filtre « Où » (pays) + tri date stable.
CREATE INDEX IF NOT EXISTS idx_catalog_country_sort ON catalog_listings (country_code, sort_at, id);

-- 4) Vitrine HireLink paginée (published = 1 AND suspended = 0, plus récentes d'abord).
CREATE INDEX IF NOT EXISTS idx_offer_public_list ON job_offers (published, suspended, created_at, id);

-- 5) Pipeline recruteur : dossiers d'une offre par statut, tri date stable.
CREATE INDEX IF NOT EXISTS idx_app_offer_status_submitted ON applications (job_offer_id, status, submitted_at, id);
