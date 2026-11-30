-- Espace formateur : compte utilisateur lié, créneau et message sur la réservation.
-- Ajoute FORMATEUR à users.role.

ALTER TABLE users
    MODIFY COLUMN role ENUM('ADMINISTRATEUR','CANDIDAT','RECRUTEUR','FORMATEUR') NOT NULL;

ALTER TABLE trainers
    ADD COLUMN user_id BIGINT NULL AFTER id,
    ADD UNIQUE INDEX uk_trainers_user (user_id),
    ADD CONSTRAINT fk_trainers_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL;

ALTER TABLE prep_reservations
    ADD COLUMN scheduled_at DATETIME(6) NULL AFTER admin_note,
    ADD COLUMN trainer_message VARCHAR(500) NULL AFTER scheduled_at;