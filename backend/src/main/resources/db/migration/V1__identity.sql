-- Identity: users, roles, permissions (RF-001, RF-002, RF-003).

CREATE TABLE app_permission (
    code        varchar(60)  PRIMARY KEY,
    description varchar(200) NOT NULL
);

CREATE TABLE app_role (
    code        varchar(40)  PRIMARY KEY,
    name        varchar(100) NOT NULL,
    description varchar(300)
);

CREATE TABLE app_role_permission (
    role_code       varchar(40) NOT NULL REFERENCES app_role (code),
    permission_code varchar(60) NOT NULL REFERENCES app_permission (code),
    PRIMARY KEY (role_code, permission_code)
);

CREATE TABLE app_user (
    id                   uuid         PRIMARY KEY,
    email                varchar(100) NOT NULL, -- same limit as SPRING_SESSION.PRINCIPAL_NAME
    display_name         varchar(150) NOT NULL,
    password_hash        varchar(100) NOT NULL,
    enabled              boolean      NOT NULL DEFAULT true,
    must_change_password boolean      NOT NULL DEFAULT false,
    failed_attempts      integer      NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
    locked_until         timestamptz,
    last_login_at        timestamptz,
    created_at           timestamptz  NOT NULL DEFAULT now(),
    updated_at           timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT app_user_email_lowercase CHECK (email = lower(email)),
    CONSTRAINT app_user_email_unique UNIQUE (email)
);

CREATE TABLE app_user_role (
    user_id   uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    role_code varchar(40) NOT NULL REFERENCES app_role (code),
    PRIMARY KEY (user_id, role_code)
);

CREATE INDEX app_user_role_role_idx ON app_user_role (role_code);
