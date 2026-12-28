-- Self-service password recovery: single-use links that expire. Only the SHA-256 of the token is stored.
CREATE TABLE password_reset_token (
    id          uuid        PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES app_user (id) ON DELETE RESTRICT,
    token_hash  char(64)    NOT NULL UNIQUE,
    created_at  timestamptz NOT NULL,
    expires_at  timestamptz NOT NULL,
    used_at     timestamptz,
    CHECK (expires_at > created_at)
);

CREATE INDEX password_reset_token_user_idx ON password_reset_token (user_id, created_at);

GRANT SELECT, INSERT, UPDATE ON password_reset_token TO ${app_role};
