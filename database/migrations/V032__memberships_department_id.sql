-- Département d'affectation d'un membre (nullable). L'offre a déjà department_id.

ALTER TABLE memberships
    ADD COLUMN department_id BIGINT NULL AFTER suspended_at,
    ADD CONSTRAINT fk_memberships_department
        FOREIGN KEY (department_id) REFERENCES organization_departments (id) ON DELETE SET NULL,
    ADD INDEX idx_memberships_department (department_id);