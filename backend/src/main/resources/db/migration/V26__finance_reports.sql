-- V26 — Finance F5: management reports and Excel export (RF-118, RF-122, RF-124, RF-126, RF-127, CA-52, CA-53, CA-57).
--
-- No tables and no views: the reports only READ the cash ledger, the balance views and the expenses, and never modify them. This
-- migration only seeds the permissions (S12, RF-127): ADMIN and DENTIST get everything; ASSISTANT gets nothing (P-28, pending
-- ratification). finance:report:receivables guards the receivables report because it names patients.

INSERT INTO app_permission (code, description) VALUES
    ('finance:report:read',        'Consultar los reportes de gestión financiera'),
    ('finance:report:receivables', 'Consultar el reporte de cartera por paciente'),
    ('finance:report:export',      'Exportar los reportes financieros a Excel');
INSERT INTO app_role_permission (role_code, permission_code)
    SELECT r.role_code, p.code
    FROM (VALUES ('ADMIN'), ('DENTIST')) AS r (role_code)
    CROSS JOIN app_permission p WHERE p.code LIKE 'finance:report:%';

-- ROLLBACK (manual). One statement per line:
--   DELETE FROM app_role_permission WHERE permission_code LIKE 'finance:report:%';
--   DELETE FROM app_permission WHERE code LIKE 'finance:report:%';
--   DELETE FROM flyway_schema_history WHERE version = '26';
