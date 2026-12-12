-- Phase 1 foundation: clinic time zone (RF-004, section 8.3), Phase 1 permissions and a reusable
-- append-only guard for history tables (patient consents, communication preferences, appointment events).

-- Time zone of the clinic. Default taken from the functional specification (section 8.3).
ALTER TABLE clinic ADD COLUMN timezone varchar(60) NOT NULL DEFAULT 'America/Bogota'
    CHECK (length(btrim(timezone)) > 0);

-- Permissions (module:action). Authorization is enforced in the backend with @PreAuthorize.
INSERT INTO app_permission (code, description) VALUES
    ('patient:read',       'Consultar fichas administrativas de pacientes'),
    ('patient:write',      'Crear y actualizar pacientes y sus responsables'),
    ('patient:deactivate', 'Desactivar y reactivar pacientes'),
    ('privacy:read',       'Consultar consentimientos de datos y preferencias de comunicación'),
    ('privacy:write',      'Registrar consentimientos de datos y preferencias de comunicación'),
    ('service:read',       'Consultar el catálogo de servicios'),
    ('service:manage',     'Administrar el catálogo de servicios'),
    ('appointment:read',   'Consultar la agenda y las citas'),
    ('appointment:write',  'Programar, reprogramar, cancelar y gestionar citas'),
    ('appointment:attend', 'Iniciar y cerrar la atención de una cita'),
    ('dashboard:read',     'Consultar el panel operativo');

INSERT INTO app_role_permission (role_code, permission_code) VALUES
    ('ADMIN', 'patient:read'), ('ADMIN', 'patient:write'), ('ADMIN', 'patient:deactivate'),
    ('ADMIN', 'privacy:read'), ('ADMIN', 'privacy:write'),
    ('ADMIN', 'service:read'), ('ADMIN', 'service:manage'),
    ('ADMIN', 'appointment:read'), ('ADMIN', 'appointment:write'),
    ('ADMIN', 'dashboard:read'),
    ('DENTIST', 'patient:read'), ('DENTIST', 'privacy:read'), ('DENTIST', 'service:read'),
    ('DENTIST', 'appointment:read'), ('DENTIST', 'appointment:attend'), ('DENTIST', 'dashboard:read'),
    ('ASSISTANT', 'patient:read'), ('ASSISTANT', 'patient:write'),
    ('ASSISTANT', 'privacy:read'), ('ASSISTANT', 'privacy:write'),
    ('ASSISTANT', 'service:read'),
    ('ASSISTANT', 'appointment:read'), ('ASSISTANT', 'appointment:write'),
    ('ASSISTANT', 'dashboard:read');

-- Generic guard for append-only history tables (the audit table keeps its own function from V3).
CREATE FUNCTION append_only_reject_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % is not allowed', TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;
