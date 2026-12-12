-- Service catalog (RF-005, v1.1 RF-083/085). Only the six service names of the specification are seeded:
-- no durations, prices or descriptions are invented; the clinic completes them from the administration screen.
CREATE TABLE service (
    id                         uuid          PRIMARY KEY,
    name                       varchar(120)  NOT NULL CHECK (length(btrim(name)) > 0),
    name_key                   varchar(120)  NOT NULL UNIQUE,   -- lower-cased name with collapsed spaces
    description                varchar(500),
    category                   varchar(60),
    suggested_duration_minutes integer       CHECK (suggested_duration_minutes BETWEEN 5 AND 480),
    price_type                 varchar(20)   CHECK (price_type IN ('FIXED', 'FROM', 'PER_UNIT', 'PER_SESSION', 'VARIABLE')),
    reference_price            numeric(12,2) CHECK (reference_price >= 0),
    active                     boolean       NOT NULL DEFAULT true,
    created_at                 timestamptz   NOT NULL DEFAULT now(),
    updated_at                 timestamptz   NOT NULL DEFAULT now()
);

INSERT INTO service (id, name, name_key) VALUES
    ('0d6f1c1e-6a0b-4d6e-9d0a-000000000001', 'Prótesis removibles', 'prótesis removibles'),
    ('0d6f1c1e-6a0b-4d6e-9d0a-000000000002', 'Prótesis fija',       'prótesis fija'),
    ('0d6f1c1e-6a0b-4d6e-9d0a-000000000003', 'Resinas',             'resinas'),
    ('0d6f1c1e-6a0b-4d6e-9d0a-000000000004', 'Aclaramiento dental', 'aclaramiento dental'),
    ('0d6f1c1e-6a0b-4d6e-9d0a-000000000005', 'Extracciones',        'extracciones'),
    ('0d6f1c1e-6a0b-4d6e-9d0a-000000000006', 'Limpiezas',           'limpiezas');

-- Services are never deleted (they are deactivated), so no DELETE.
GRANT SELECT, INSERT, UPDATE ON service TO ${app_role};
