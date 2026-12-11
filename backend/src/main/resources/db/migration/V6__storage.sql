-- Private file storage metadata (RF-046 preparation). File bytes live outside the database and outside
-- any public directory; only metadata and the SHA-256 digest are stored here.
CREATE TABLE stored_file (
    id            uuid         PRIMARY KEY,
    storage_key   uuid         NOT NULL,
    original_name varchar(255) NOT NULL,
    content_type  varchar(100) NOT NULL,
    size_bytes    bigint       NOT NULL,
    sha256        char(64)     NOT NULL,
    category      varchar(30)  NOT NULL,
    uploaded_by   uuid         NOT NULL REFERENCES app_user (id),
    created_at    timestamptz  NOT NULL DEFAULT now(),
    deleted_at    timestamptz,
    CONSTRAINT stored_file_key_unique UNIQUE (storage_key),
    CONSTRAINT stored_file_size_positive CHECK (size_bytes > 0),
    CONSTRAINT stored_file_sha256_hex CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT stored_file_content_type_shape CHECK (content_type ~ '^[a-z]+/[a-z0-9.+-]+$'),
    CONSTRAINT stored_file_category_allowed CHECK (category IN ('GENERAL', 'DOCUMENT', 'CONSENT_TEMPLATE'))
);

CREATE INDEX stored_file_uploaded_by_idx ON stored_file (uploaded_by);

INSERT INTO app_permission (code, description) VALUES
    ('file:read',  'Consultar y descargar archivos privados'),
    ('file:write', 'Almacenar archivos privados');

-- Only the administrator receives file permissions for now.
INSERT INTO app_role_permission (role_code, permission_code) VALUES
    ('ADMIN', 'file:read'),
    ('ADMIN', 'file:write');
