-- Retire le délai promis response_sla_days des offres.
-- À appliquer manuellement sur la base officielle (le runner refuse hirelink).

ALTER TABLE job_offers DROP COLUMN response_sla_days;