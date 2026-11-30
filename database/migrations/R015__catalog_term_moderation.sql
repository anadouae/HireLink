-- Roll back V015; this removes all submitted and approved terms.
-- Execute only on the intended test database.

DROP TABLE IF EXISTS catalog_term_submissions;
