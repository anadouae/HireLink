-- Date certaine : le premier créneau d'un accompagnement peut être retenu le temps du paiement.
-- held_until renseigné = créneau retenu 10 min, le temps de la page de paiement.
ALTER TABLE expert_slots ADD COLUMN IF NOT EXISTS held_until DATETIME(6) NULL;
