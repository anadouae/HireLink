-- Liste d'attente « me prévenir » : un candidat peut s'inscrire sur un pack (et éventuellement sur un expert)
-- quand l'expert a atteint son plafond ou qu'aucun créneau n'est libre, et être prévenu dès qu'une place
-- ou une disponibilité se libère. Table additive, aucune donnée existante modifiée.
CREATE TABLE IF NOT EXISTS prep_waitlist (
  id BIGINT NOT NULL AUTO_INCREMENT,
  candidate_user_id BIGINT NOT NULL,
  pack_id BIGINT NOT NULL,
  trainer_id BIGINT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'WAITING',
  notified_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_prep_wait_candidate (candidate_user_id, status),
  KEY idx_prep_wait_pack (pack_id, trainer_id, status, created_at),
  CONSTRAINT fk_prep_wait_candidate FOREIGN KEY (candidate_user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT fk_prep_wait_pack FOREIGN KEY (pack_id) REFERENCES prep_packs (id) ON DELETE CASCADE,
  CONSTRAINT fk_prep_wait_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
