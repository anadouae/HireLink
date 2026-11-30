-- T04 finition : supprimer une offre doit retirer ses étapes de pipeline (évite FK bloquante).
-- Les candidatures gardent pipeline_stage_id en SET NULL.
SET @db := DATABASE();

SET @fk_ops := (
  SELECT CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE
  WHERE TABLE_SCHEMA=@db AND TABLE_NAME='offer_pipeline_stages' AND COLUMN_NAME='job_offer_id'
    AND REFERENCED_TABLE_NAME='job_offers'
  LIMIT 1
);
SET @sql := IF(@fk_ops IS NULL, 'SELECT 1',
  CONCAT('ALTER TABLE offer_pipeline_stages DROP FOREIGN KEY `', @fk_ops, '`'));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

ALTER TABLE offer_pipeline_stages
  ADD CONSTRAINT fk_ops_offer FOREIGN KEY (job_offer_id) REFERENCES job_offers (id) ON DELETE CASCADE;

SET @fk_app := (
  SELECT CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE
  WHERE TABLE_SCHEMA=@db AND TABLE_NAME='applications' AND COLUMN_NAME='pipeline_stage_id'
    AND REFERENCED_TABLE_NAME='offer_pipeline_stages'
  LIMIT 1
);
SET @sql := IF(@fk_app IS NULL, 'SELECT 1',
  CONCAT('ALTER TABLE applications DROP FOREIGN KEY `', @fk_app, '`'));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

ALTER TABLE applications
  ADD CONSTRAINT fk_app_pipeline_stage FOREIGN KEY (pipeline_stage_id) REFERENCES offer_pipeline_stages (id) ON DELETE SET NULL;
