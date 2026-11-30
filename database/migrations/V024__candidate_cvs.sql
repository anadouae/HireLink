-- Bibliothèque multi-CV candidat (T01). Les candidatures gardent leur propre copie (T02).
CREATE TABLE IF NOT EXISTS candidate_cvs (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  label VARCHAR(160) NOT NULL,
  file_name VARCHAR(255) NOT NULL,
  storage_name VARCHAR(255) NOT NULL,
  sections_json TEXT NULL,
  is_primary TINYINT(1) NOT NULL DEFAULT 0,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_candidate_cvs_user (user_id),
  KEY idx_candidate_cvs_user_primary (user_id, is_primary),
  CONSTRAINT fk_candidate_cvs_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Amorçage : CV déjà présent sur le profil ? entrée principale.
INSERT INTO candidate_cvs (user_id, label, file_name, storage_name, sections_json, is_primary, created_at, updated_at)
SELECT u.id,
       COALESCE(NULLIF(TRIM(u.cv_file_name), ''), 'CV principal'),
       COALESCE(NULLIF(TRIM(u.cv_file_name), ''), 'cv.pdf'),
       u.cv_storage_name,
       u.cv_sections,
       1,
       CURRENT_TIMESTAMP(6),
       CURRENT_TIMESTAMP(6)
FROM users u
WHERE u.cv_storage_name IS NOT NULL
  AND TRIM(u.cv_storage_name) <> ''
  AND NOT EXISTS (
    SELECT 1 FROM candidate_cvs c WHERE c.user_id = u.id AND c.storage_name = u.cv_storage_name
  );
