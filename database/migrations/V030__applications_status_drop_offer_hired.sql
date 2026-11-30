-- Retire OFFER et HIRED de applications.status.
-- Le parcours positif s'arrête à INTERVIEW ; REJECTED et WITHDRAWN restent.
-- À appliquer manuellement sur la base officielle (le runner refuse hirelink).
-- Préalable : aucune ligne applications avec status HIRED ou OFFER.

ALTER TABLE applications
    MODIFY COLUMN status ENUM('SUBMITTED','SCREENING','SHORTLISTED','INTERVIEW','REJECTED','WITHDRAWN') NOT NULL;
