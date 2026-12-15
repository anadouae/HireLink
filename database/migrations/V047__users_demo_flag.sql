-- V047 : marquage des comptes de démonstration, exposé par l'API (badge « DÉMO »).
-- Migration strictement additive : aucune table ni colonne existante n'est supprimée ou renommée.
ALTER TABLE users
  ADD COLUMN IF NOT EXISTS is_demo TINYINT(1) NOT NULL DEFAULT 0 AFTER active;

-- Comptes créés par les jeux de démonstration (DataSeeder, PlanTestAccountsSeeder, e2e).
-- Seul le drapeau change : aucune donnée métier n'est modifiée.
UPDATE users
   SET is_demo = 1
 WHERE is_demo = 0
   AND (email LIKE '%@hirelink.ma'
     OR email LIKE '%@hirelink.test'
     OR email LIKE '%@atlasdigital.ma'
     OR email IN ('s.elamrani@gmail.com', 'y.idrissi@outlook.com', 'a.tazi@gmail.com',
                  'o.fassi@gmail.com', 'i.chraibi@gmail.com'));
