-- Weekly opening hours of the clinic (RF-004), in the clinic's local time. Weekday is ISO: 1 = Monday. No rows means
-- the hours have not been configured.
CREATE TABLE clinic_opening_hours (
    weekday   smallint NOT NULL CHECK (weekday BETWEEN 1 AND 7),
    opens_at  time     NOT NULL,
    closes_at time     NOT NULL,
    PRIMARY KEY (weekday, opens_at),
    CONSTRAINT clinic_opening_hours_order CHECK (opens_at < closes_at)
);

GRANT SELECT, INSERT, DELETE ON clinic_opening_hours TO ${app_role};
