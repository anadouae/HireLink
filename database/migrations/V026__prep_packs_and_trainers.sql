-- T10 formateurs partenaires · T11 packs preparation professionnelle (ponctuels, hors abonnement)
CREATE TABLE IF NOT EXISTS trainers (
  id BIGINT NOT NULL AUTO_INCREMENT,
  full_name VARCHAR(120) NOT NULL,
  specialties VARCHAR(400) NULL,
  availability_note VARCHAR(500) NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
  active TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_trainers_active (active, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS prep_packs (
  id BIGINT NOT NULL AUTO_INCREMENT,
  code VARCHAR(32) NOT NULL,
  label VARCHAR(120) NOT NULL,
  description VARCHAR(2000) NULL,
  content_summary VARCHAR(2000) NULL,
  price_ttc_mad INT NOT NULL,
  currency VARCHAR(8) NOT NULL DEFAULT 'MAD',
  active TINYINT(1) NOT NULL DEFAULT 1,
  sort_order INT NOT NULL DEFAULT 0,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_prep_packs_code (code),
  KEY idx_prep_packs_active (active, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS prep_reservations (
  id BIGINT NOT NULL AUTO_INCREMENT,
  candidate_user_id BIGINT NOT NULL,
  pack_id BIGINT NOT NULL,
  trainer_id BIGINT NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
  payment_status VARCHAR(24) NOT NULL DEFAULT 'UNPAID',
  payment_ref VARCHAR(64) NULL,
  idempotency_key VARCHAR(80) NULL,
  amount_ttc INT NOT NULL,
  currency VARCHAR(8) NOT NULL DEFAULT 'MAD',
  candidate_note VARCHAR(1000) NULL,
  admin_note VARCHAR(1000) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_prep_res_idem (idempotency_key),
  KEY idx_prep_res_candidate (candidate_user_id),
  KEY idx_prep_res_status (status),
  KEY idx_prep_res_trainer (trainer_id),
  CONSTRAINT fk_prep_res_candidate FOREIGN KEY (candidate_user_id) REFERENCES users (id),
  CONSTRAINT fk_prep_res_pack FOREIGN KEY (pack_id) REFERENCES prep_packs (id),
  CONSTRAINT fk_prep_res_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO prep_packs (code, label, description, content_summary, price_ttc_mad, currency, active, sort_order)
SELECT 'CV', 'Pack CV',
       'Correction et optimisation de votre CV par un formateur partenaire.',
       'Relecture · structure · formulations · mots-cles metier. Aucun document n''est partage hors HireLink.',
       299, 'MAD', 1, 10
WHERE NOT EXISTS (SELECT 1 FROM prep_packs WHERE code = 'CV');

INSERT INTO prep_packs (code, label, description, content_summary, price_ttc_mad, currency, active, sort_order)
SELECT 'LINKEDIN', 'Pack LinkedIn',
       'Optimisation de votre profil professionnel LinkedIn.',
       'Titre · accroche · experiences · mots-cles. Prestation ponctuelle, distincte des formules HireLink.',
       249, 'MAD', 1, 20
WHERE NOT EXISTS (SELECT 1 FROM prep_packs WHERE code = 'LINKEDIN');

INSERT INTO prep_packs (code, label, description, content_summary, price_ttc_mad, currency, active, sort_order)
SELECT 'COMPLET', 'Pack complet',
       'CV + LinkedIn + preparation aux entretiens RH et techniques.',
       'Accompagnement combine. Paiement simule en environnement de demonstration.',
       599, 'MAD', 1, 30
WHERE NOT EXISTS (SELECT 1 FROM prep_packs WHERE code = 'COMPLET');
