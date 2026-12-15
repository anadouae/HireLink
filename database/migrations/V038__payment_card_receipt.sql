-- Reçu de paiement : 4 derniers chiffres et marque uniquement (jamais le PAN ni le CVC).
ALTER TABLE payment_transactions
  ADD COLUMN IF NOT EXISTS card_last4 VARCHAR(4) NULL,
  ADD COLUMN IF NOT EXISTS card_brand VARCHAR(32) NULL;
