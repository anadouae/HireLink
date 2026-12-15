-- V048 : préavis de préparation configurable par pack et par expert.
-- Migration strictement additive : aucune table ni colonne existante n'est supprimée, renommée ou remise à zéro.
-- Préavis effectif = le plus long entre le plancher plateforme (12 h), le préavis du pack et celui de l'expert.
-- NULL = seul le plancher plateforme s'applique.

ALTER TABLE prep_packs
  ADD COLUMN IF NOT EXISTS lead_time_hours INT NULL;

ALTER TABLE trainers
  ADD COLUMN IF NOT EXISTS lead_time_hours INT NULL;
