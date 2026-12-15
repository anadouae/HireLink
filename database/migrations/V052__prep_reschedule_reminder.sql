-- Report : une séance planifiée ne peut être changée que jusqu'à 48 h avant, et une seule fois par accompagnement.
-- Rappel J-1 : une seule alerte par séance planifiée, envoyée dans les 24 heures qui la précèdent.
ALTER TABLE prep_reservations ADD COLUMN IF NOT EXISTS reschedules INT NOT NULL DEFAULT 0;
ALTER TABLE prep_reservations ADD COLUMN IF NOT EXISTS reminder_sent_at DATETIME(6) NULL;
