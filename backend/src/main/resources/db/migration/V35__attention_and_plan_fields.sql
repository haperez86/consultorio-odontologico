-- R5.4-C. Everything is optional, so existing rows stay valid and untouched.
ALTER TABLE clinical_encounter
    ADD COLUMN assessment       text,
    ADD COLUMN prognosis        text,
    ADD COLUMN supplies         text,
    ADD COLUMN incidents        text,
    ADD COLUMN patient_response text;

-- Tooth, arch, quadrant or anatomical zone in the professional's words; the odontogram is not part of version 1.
ALTER TABLE encounter_procedure ADD COLUMN anatomical_area varchar(100);
ALTER TABLE treatment_item ADD COLUMN anatomical_area varchar(100);

ALTER TABLE treatment_plan
    ADD COLUMN justification text,
    ADD COLUMN accepted_at   timestamptz,
    ADD COLUMN accepted_by   uuid REFERENCES app_user (id),
    ADD CONSTRAINT treatment_plan_acceptance CHECK ((accepted_at IS NULL) = (accepted_by IS NULL));

ALTER TABLE treatment_event DROP CONSTRAINT treatment_event_event_type_check;
ALTER TABLE treatment_event ADD CONSTRAINT treatment_event_event_type_check CHECK (event_type IN
    ('PLAN_CREATED', 'PLAN_UPDATED', 'PLAN_STATUS', 'ITEM_ADDED', 'ITEM_UPDATED', 'ITEM_STATUS',
     'PLAN_ACCEPTED', 'PLAN_REJECTED'));
