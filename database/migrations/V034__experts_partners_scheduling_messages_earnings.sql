-- V034 : experts partenaires (candidatures, profils publiés, packs, accès par lien),
-- planning croisé, messagerie par réservation, gains 85 % expert / 15 % plateforme.
-- Textes des 3 packs recentrés sur les besoins des candidats (codes : CV, ENTRETIEN, COMPLET).
-- Les identifiants des packs et les réservations existantes ne changent pas.

ALTER TABLE trainers
    ADD COLUMN email VARCHAR(180) NULL AFTER full_name,
    ADD COLUMN phone VARCHAR(40) NULL AFTER email,
    ADD COLUMN bio VARCHAR(1500) NULL AFTER phone,
    ADD COLUMN profile_url VARCHAR(300) NULL AFTER bio,
    ADD COLUMN domains VARCHAR(120) NULL AFTER profile_url,
    ADD COLUMN delivery_methods VARCHAR(120) NULL AFTER domains,
    ADD COLUMN photo_storage VARCHAR(200) NULL AFTER delivery_methods,
    ADD COLUMN published TINYINT(1) NOT NULL DEFAULT 0 AFTER active;

CREATE TABLE expert_applications (
  id BIGINT NOT NULL AUTO_INCREMENT,
  full_name VARCHAR(120) NOT NULL,
  email VARCHAR(180) NOT NULL,
  phone VARCHAR(40) NULL,
  domains VARCHAR(120) NOT NULL,
  delivery_methods VARCHAR(120) NOT NULL,
  bio VARCHAR(1500) NOT NULL,
  profile_url VARCHAR(300) NULL,
  proof_storage VARCHAR(200) NOT NULL,
  proof_name VARCHAR(160) NOT NULL,
  proof_size INT NOT NULL,
  consent_at DATETIME(6) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  admin_note VARCHAR(1000) NULL,
  reviewed_by_user_id BIGINT NULL,
  reviewed_at DATETIME(6) NULL,
  trainer_id BIGINT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_expert_app_status (status, created_at),
  KEY idx_expert_app_email (email),
  CONSTRAINT fk_expert_app_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES users (id) ON DELETE SET NULL,
  CONSTRAINT fk_expert_app_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE trainer_packs (
  trainer_id BIGINT NOT NULL,
  pack_id BIGINT NOT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (trainer_id, pack_id),
  KEY idx_trainer_packs_pack (pack_id),
  CONSTRAINT fk_trainer_packs_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE,
  CONSTRAINT fk_trainer_packs_pack FOREIGN KEY (pack_id) REFERENCES prep_packs (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Lien d'accès sans mot de passe : seul le SHA-256 du jeton est conservé (usage unique, 7 jours).
CREATE TABLE expert_access_tokens (
  id BIGINT NOT NULL AUTO_INCREMENT,
  trainer_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  token_hash CHAR(64) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  used_at DATETIME(6) NULL,
  revoked_at DATETIME(6) NULL,
  created_by_user_id BIGINT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_expert_token_hash (token_hash),
  KEY idx_expert_token_trainer (trainer_id),
  CONSTRAINT fk_expert_token_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE,
  CONSTRAINT fk_expert_token_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT fk_expert_token_creator FOREIGN KEY (created_by_user_id) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE prep_reservations
    ADD COLUMN trainer_accepted_at DATETIME(6) NULL AFTER trainer_id;

-- Réservations déjà attribuées avant V034 : considérées comme acceptées par l'expert.
UPDATE prep_reservations SET trainer_accepted_at = updated_at
WHERE trainer_id IS NOT NULL AND trainer_accepted_at IS NULL;

CREATE TABLE expert_slots (
  id BIGINT NOT NULL AUTO_INCREMENT,
  trainer_id BIGINT NOT NULL,
  starts_at DATETIME(6) NOT NULL,
  ends_at DATETIME(6) NOT NULL,
  reservation_id BIGINT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_expert_slot_reservation (reservation_id),
  KEY idx_expert_slot_trainer (trainer_id, starts_at),
  CONSTRAINT fk_expert_slot_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id) ON DELETE CASCADE,
  CONSTRAINT fk_expert_slot_reservation FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE prep_availabilities (
  id BIGINT NOT NULL AUTO_INCREMENT,
  reservation_id BIGINT NOT NULL,
  starts_at DATETIME(6) NOT NULL,
  ends_at DATETIME(6) NOT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_prep_avail_res (reservation_id, starts_at),
  CONSTRAINT fk_prep_avail_res FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE prep_messages (
  id BIGINT NOT NULL AUTO_INCREMENT,
  reservation_id BIGINT NOT NULL,
  sender_user_id BIGINT NOT NULL,
  sender_role VARCHAR(16) NOT NULL,
  body VARCHAR(2000) NOT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_prep_msg_res (reservation_id, id),
  CONSTRAINT fk_prep_msg_res FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id) ON DELETE CASCADE,
  CONSTRAINT fk_prep_msg_sender FOREIGN KEY (sender_user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Gains : calculés à la clôture de la séance à partir du montant payé (prix figé à la réservation).
CREATE TABLE prep_earnings (
  id BIGINT NOT NULL AUTO_INCREMENT,
  reservation_id BIGINT NOT NULL,
  trainer_id BIGINT NOT NULL,
  gross_amount DECIMAL(10,2) NOT NULL,
  expert_amount DECIMAL(10,2) NOT NULL,
  platform_amount DECIMAL(10,2) NOT NULL,
  expert_share_pct INT NOT NULL,
  currency VARCHAR(8) NOT NULL DEFAULT 'MAD',
  status VARCHAR(16) NOT NULL DEFAULT 'DUE',
  payout_ref VARCHAR(80) NULL,
  paid_at DATETIME(6) NULL,
  paid_by_user_id BIGINT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_prep_earning_res (reservation_id),
  KEY idx_prep_earning_trainer (trainer_id, status),
  CONSTRAINT fk_prep_earning_res FOREIGN KEY (reservation_id) REFERENCES prep_reservations (id),
  CONSTRAINT fk_prep_earning_trainer FOREIGN KEY (trainer_id) REFERENCES trainers (id),
  CONSTRAINT fk_prep_earning_payer FOREIGN KEY (paid_by_user_id) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Packs : mêmes identifiants et mêmes prix, textes centrés sur le besoin réel du candidat.
UPDATE prep_packs
SET label = 'CV lisible par les logiciels de tri',
    description = 'Votre CV est souvent filtré par un logiciel de tri (ATS) avant d''être lu. Un expert partenaire le revoit avec vous pour qu''il passe ce filtre et vise le poste qui vous intéresse.',
    content_summary = 'Une séance avec un expert, réservée sur un créneau commun · Revue de votre CV face à une offre visée : structure, rubriques, mots-clés · Corrections expliquées pendant la séance · Retour écrit de l''expert dans la messagerie de la réservation · Séance en visio, par téléphone ou en présentiel, selon la méthode de l''expert',
    updated_at = CURRENT_TIMESTAMP(6)
WHERE code = 'CV';

UPDATE prep_packs
SET code = 'ENTRETIEN',
    label = 'Préparer ses entretiens',
    description = 'Pour savoir quoi répondre aux questions qui reviennent dans presque tous les entretiens, avec des exemples tirés de votre parcours.',
    content_summary = 'Une séance avec un expert, réservée sur un créneau commun · Les questions fréquentes travaillées une à une : présentation, motivations, qualités et défauts, salaire · Une méthode pour construire vos réponses avec des exemples concrets · Les questions à poser au recruteur · Retour écrit de l''expert dans la messagerie de la réservation',
    updated_at = CURRENT_TIMESTAMP(6)
WHERE code = 'LINKEDIN';

UPDATE prep_packs
SET label = 'Pack premier emploi',
    description = 'Pour viser un premier poste : un CV qui passe les logiciels de tri, la préparation aux questions et un entretien blanc mené comme un vrai recrutement.',
    content_summary = 'Une séance complète avec un expert, réservée sur un créneau commun · Revue du CV pour les logiciels de tri · Préparation aux questions fréquentes · Un entretien blanc mené par l''expert · Retour écrit sur vos points forts et ce qu''il reste à travailler, dans la messagerie de la réservation',
    updated_at = CURRENT_TIMESTAMP(6)
WHERE code = 'COMPLET';
