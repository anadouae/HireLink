-- V015: Candidate-submitted free-form terms require administrator approval
-- before they appear in shared catalog suggestions.
-- Apply only to hirelink_test unless separately authorized.

CREATE TABLE IF NOT EXISTS catalog_term_submissions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    kind VARCHAR(32) NOT NULL,
    label VARCHAR(160) NOT NULL,
    normalized_label VARCHAR(160) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    submitted_by BIGINT NOT NULL,
    reviewed_by BIGINT NULL,
    submitted_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reviewed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_catalog_term_kind_label (kind, normalized_label),
    KEY idx_catalog_term_status (status, submitted_at),
    CONSTRAINT fk_catalog_term_submitter
        FOREIGN KEY (submitted_by) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_catalog_term_reviewer
        FOREIGN KEY (reviewed_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
