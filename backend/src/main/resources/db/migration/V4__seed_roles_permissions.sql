-- Reference data: roles and permissions (specification section 4).
INSERT INTO app_permission (code, description) VALUES
    ('user:read',     'Consultar usuarios'),
    ('user:manage',   'Crear y administrar usuarios, roles y accesos'),
    ('role:read',     'Consultar roles y permisos'),
    ('clinic:read',   'Consultar la configuración del consultorio'),
    ('clinic:update', 'Actualizar la configuración del consultorio'),
    ('audit:read',    'Consultar la auditoría');

INSERT INTO app_role (code, name, description) VALUES
    ('ADMIN',     'Administrador del consultorio', 'Administra usuarios, configuración y auditoría'),
    ('DENTIST',   'Odontólogo principal',          'Profesional responsable de la atención'),
    ('ASSISTANT', 'Auxiliar / recepción',          'Apoyo administrativo y asistencial');

INSERT INTO app_role_permission (role_code, permission_code)
    SELECT 'ADMIN', code FROM app_permission;

INSERT INTO app_role_permission (role_code, permission_code) VALUES
    ('DENTIST',   'clinic:read'),
    ('ASSISTANT', 'clinic:read');
