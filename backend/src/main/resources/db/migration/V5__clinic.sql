-- Clinic configuration (RF-004). One single clinic: a single-row table. Only the display name is seeded;
-- every other value is administrable and stays NULL until the clinic provides it (no invented data).
CREATE TABLE clinic (
    id            smallint     PRIMARY KEY CHECK (id = 1),
    display_name  varchar(150) NOT NULL CHECK (length(btrim(display_name)) > 0),
    legal_name    varchar(200),
    tagline       varchar(200),
    phone         varchar(30),
    email         varchar(254),
    address       varchar(250),
    city          varchar(100),
    primary_color char(7)      CHECK (primary_color ~ '^#[0-9A-Fa-f]{6}$'),
    accent_color  char(7)      CHECK (accent_color ~ '^#[0-9A-Fa-f]{6}$'),
    updated_at    timestamptz  NOT NULL DEFAULT now()
);

INSERT INTO clinic (id, display_name) VALUES (1, 'Salud & Estética Dental');

-- Professionals shown by the clinic. Intentionally empty: they are entered by the administrator.
CREATE TABLE clinic_professional (
    id             uuid         PRIMARY KEY,
    full_name      varchar(150) NOT NULL CHECK (length(btrim(full_name)) > 0),
    title          varchar(100),
    specialty      varchar(100),
    license_number varchar(50),
    display_order  integer      NOT NULL DEFAULT 0,
    active         boolean      NOT NULL DEFAULT true,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    updated_at     timestamptz  NOT NULL DEFAULT now()
);
