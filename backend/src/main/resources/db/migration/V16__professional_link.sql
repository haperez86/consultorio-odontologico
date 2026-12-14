-- Professional link: ties an application account (app_user) to the clinic's official professional profile
-- (clinic_professional), with an independent permission, an immutable history and an immutable copy of the professional's
-- data for every document issued from now on (RF-004, RF-038, FL-12).
--
-- Preconditions (this migration fails, and rolls back as a whole, if they are not met):
--   * no two ACTIVE clinic_professional rows share a license number (case and edge-space insensitive);
--   * no clinic_professional.license_number is blank.
-- Check them before applying:
--   SELECT lower(btrim(license_number)), count(*) FROM clinic_professional
--    WHERE active AND license_number IS NOT NULL GROUP BY 1 HAVING count(*) > 1;
--   SELECT id FROM clinic_professional WHERE license_number IS NOT NULL AND length(btrim(license_number)) = 0;
--
-- Not done on purpose: no column is added to app_user, V1..V15 are untouched, and documents issued before this migration
-- get NO retroactive snapshot (no historical evidence is invented; see professional_link_cutover).

-- 1. Independent permission, granted explicitly and only to ADMIN ---------------------------------------------------
INSERT INTO app_permission (code, description) VALUES
    ('professional:link', 'Asociar y desvincular usuarios con perfiles profesionales (exclusivo; no incluye editar perfiles)');
INSERT INTO app_role_permission (role_code, permission_code) VALUES ('ADMIN', 'professional:link');

-- 2. Cutover marker: documents issued before this instant are historical and keep their historical rules -------------
CREATE TABLE professional_link_cutover (
    id         smallint    PRIMARY KEY CHECK (id = 1),
    applied_at timestamptz NOT NULL DEFAULT now()
);
INSERT INTO professional_link_cutover (id) VALUES (1);
CREATE FUNCTION professional_link_cutover_guard() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'the professional link cutover marker is immutable' USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER professional_link_cutover_guard_trg BEFORE UPDATE OR DELETE ON professional_link_cutover
    FOR EACH ROW EXECUTE FUNCTION professional_link_cutover_guard();

-- 3. Account <-> profile association. Current = unlinked_at IS NULL. Rows are only inserted and then closed -----------
CREATE TABLE app_user_professional_link (
    id              uuid         PRIMARY KEY,
    user_id         uuid         NOT NULL REFERENCES app_user (id) ON DELETE RESTRICT,
    professional_id uuid         NOT NULL REFERENCES clinic_professional (id) ON DELETE RESTRICT,
    linked_at       timestamptz  NOT NULL DEFAULT now(),
    linked_by       uuid         NOT NULL REFERENCES app_user (id) ON DELETE RESTRICT,
    link_note       varchar(300),
    unlinked_at     timestamptz,
    unlinked_by     uuid         REFERENCES app_user (id) ON DELETE RESTRICT,
    unlink_reason   varchar(300),
    -- Nobody links or unlinks their own account. (Two independent accounts of the same person, an ADMIN one and a
    -- DENTIST one, are two different accounts: that is allowed provisionally.)
    CONSTRAINT link_not_self        CHECK (linked_by <> user_id),
    CONSTRAINT unlink_not_self      CHECK (unlinked_by IS NULL OR unlinked_by <> user_id),
    CONSTRAINT link_unlink_complete CHECK (
           (unlinked_at IS NULL AND unlinked_by IS NULL AND unlink_reason IS NULL)
        OR (unlinked_at IS NOT NULL AND unlinked_by IS NOT NULL
            AND coalesce(length(btrim(unlink_reason)), 0) BETWEEN 3 AND 300)),  -- NULL must not pass a CHECK
    CONSTRAINT link_unlink_after_link CHECK (unlinked_at IS NULL OR unlinked_at >= linked_at)
);
CREATE UNIQUE INDEX link_one_active_per_user         ON app_user_professional_link (user_id)         WHERE unlinked_at IS NULL;
CREATE UNIQUE INDEX link_one_active_per_professional ON app_user_professional_link (professional_id) WHERE unlinked_at IS NULL;
CREATE INDEX link_user_history_idx         ON app_user_professional_link (user_id, linked_at DESC);
CREATE INDEX link_professional_history_idx ON app_user_professional_link (professional_id, linked_at DESC);

CREATE FUNCTION professional_link_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'professional links are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;

    IF TG_OP = 'INSERT' THEN
        IF NEW.unlinked_at IS NOT NULL THEN
            RAISE EXCEPTION 'a professional link must be created active' USING ERRCODE = 'restrict_violation';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM app_user_role WHERE user_id = NEW.user_id AND role_code = 'DENTIST') THEN
            RAISE EXCEPTION 'only users with the DENTIST role can be linked to a professional profile'
                USING ERRCODE = 'restrict_violation';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM app_user WHERE id = NEW.user_id AND enabled) THEN
            RAISE EXCEPTION 'the user must be enabled' USING ERRCODE = 'restrict_violation';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM clinic_professional WHERE id = NEW.professional_id AND active) THEN
            RAISE EXCEPTION 'the professional profile must be active' USING ERRCODE = 'restrict_violation';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM app_user u
                         JOIN app_user_role ur ON ur.user_id = u.id
                         JOIN app_role_permission rp ON rp.role_code = ur.role_code
                        WHERE u.id = NEW.linked_by AND u.enabled AND rp.permission_code = 'professional:link') THEN
            RAISE EXCEPTION 'the acting user lacks the professional:link permission' USING ERRCODE = 'restrict_violation';
        END IF;
        RETURN NEW;
    END IF;

    -- UPDATE: only a current link can be CLOSED; a closed one is immutable
    IF OLD.unlinked_at IS NOT NULL THEN
        RAISE EXCEPTION 'a closed professional link cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.id <> OLD.id OR NEW.user_id <> OLD.user_id OR NEW.professional_id <> OLD.professional_id
       OR NEW.linked_at <> OLD.linked_at OR NEW.linked_by <> OLD.linked_by
       OR NEW.link_note IS DISTINCT FROM OLD.link_note THEN
        RAISE EXCEPTION 'the identity of a professional link cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.unlinked_at IS NULL THEN
        RAISE EXCEPTION 'a professional link can only be closed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM app_user u
                     JOIN app_user_role ur ON ur.user_id = u.id
                     JOIN app_role_permission rp ON rp.role_code = ur.role_code
                    WHERE u.id = NEW.unlinked_by AND u.enabled AND rp.permission_code = 'professional:link') THEN
        RAISE EXCEPTION 'the acting user lacks the professional:link permission' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER professional_link_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON app_user_professional_link
    FOR EACH ROW EXECUTE FUNCTION professional_link_guard();

-- 4. Immutable copy of the responsible professional, one per document issued from now on -----------------------------
-- Canonical fingerprint, computed by the database (the application never supplies it).
CREATE FUNCTION professional_snapshot_hash(p_document_id uuid, p_professional_id uuid, p_user_id uuid,
                                           p_full_name text, p_title text, p_specialty text, p_license text)
RETURNS char(64) AS $$
    SELECT encode(sha256(convert_to(
        'document=' || p_document_id::text || E'\n' ||
        'professional=' || p_professional_id::text || E'\n' ||
        'user=' || p_user_id::text || E'\n' ||
        'full_name=' || coalesce(p_full_name, '') || E'\n' ||
        'title=' || coalesce(p_title, '') || E'\n' ||
        'specialty=' || coalesce(p_specialty, '') || E'\n' ||
        'license=' || coalesce(p_license, ''), 'UTF8')), 'hex')::char(64)
$$ LANGUAGE sql STABLE;

CREATE TABLE document_professional_snapshot (
    document_id     uuid         PRIMARY KEY REFERENCES patient_document (id) ON DELETE RESTRICT,
    link_id         uuid         NOT NULL REFERENCES app_user_professional_link (id) ON DELETE RESTRICT,
    professional_id uuid         NOT NULL REFERENCES clinic_professional (id) ON DELETE RESTRICT,
    user_id         uuid         NOT NULL REFERENCES app_user (id) ON DELETE RESTRICT,
    full_name       varchar(150) NOT NULL CHECK (length(btrim(full_name)) > 0),
    title           varchar(100),
    specialty       varchar(100),
    license_number  varchar(50)  NOT NULL CHECK (length(btrim(license_number)) > 0),
    snapshot_sha256 char(64)     NOT NULL CHECK (snapshot_sha256 ~ '^[0-9a-f]{64}$'),
    captured_at     timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX document_professional_snapshot_prof_idx ON document_professional_snapshot (professional_id);
CREATE INDEX document_professional_snapshot_user_idx ON document_professional_snapshot (user_id);

-- The snapshot must be inserted AFTER the issuing UPDATE of patient_document (issued_by) and in the same transaction:
-- every rule below is evaluated against the live rows of that transaction.
CREATE FUNCTION document_professional_snapshot_guard() RETURNS trigger AS $$
DECLARE
    v_link app_user_professional_link%ROWTYPE;
    v_prof clinic_professional%ROWTYPE;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'a professional snapshot of an issued document is immutable' USING ERRCODE = 'restrict_violation';
    END IF;

    -- The responsible professional is the one who issues (and signs) the document.
    IF NOT EXISTS (SELECT 1 FROM patient_document WHERE id = NEW.document_id AND issued_by = NEW.user_id) THEN
        RAISE EXCEPTION 'the snapshot user must be the user who issues the document' USING ERRCODE = 'restrict_violation';
    END IF;
    -- A single responsible professional per document: another dentist participant is rejected.
    IF EXISTS (SELECT 1 FROM document_participant
                WHERE document_id = NEW.document_id AND role IN ('DENTIST', 'ORTHODONTIST')
                  AND user_id IS DISTINCT FROM NEW.user_id) THEN
        RAISE EXCEPTION 'the document has a professional participant who is not the issuing professional'
            USING ERRCODE = 'restrict_violation';
    END IF;

    -- The link must be the CURRENT one of that user, pointing at the stated profile, and the account must still qualify.
    SELECT * INTO v_link FROM app_user_professional_link WHERE id = NEW.link_id;
    IF NOT FOUND OR v_link.unlinked_at IS NOT NULL
       OR v_link.user_id <> NEW.user_id OR v_link.professional_id <> NEW.professional_id THEN
        RAISE EXCEPTION 'the snapshot must use the active link of the issuing user and its own professional profile'
            USING ERRCODE = 'restrict_violation';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM app_user WHERE id = NEW.user_id AND enabled)
       OR NOT EXISTS (SELECT 1 FROM app_user_role WHERE user_id = NEW.user_id AND role_code = 'DENTIST') THEN
        RAISE EXCEPTION 'the issuing user must be enabled and keep the DENTIST role' USING ERRCODE = 'restrict_violation';
    END IF;

    -- The copied values are those of the live, active profile (invented data is not accepted).
    SELECT * INTO v_prof FROM clinic_professional WHERE id = NEW.professional_id;
    IF NOT FOUND OR NOT v_prof.active
       OR v_prof.full_name IS DISTINCT FROM NEW.full_name
       OR v_prof.title     IS DISTINCT FROM NEW.title
       OR v_prof.specialty IS DISTINCT FROM NEW.specialty
       OR v_prof.license_number IS DISTINCT FROM NEW.license_number THEN
        RAISE EXCEPTION 'the snapshot values must match the active professional profile' USING ERRCODE = 'restrict_violation';
    END IF;

    NEW.snapshot_sha256 := professional_snapshot_hash(NEW.document_id, NEW.professional_id, NEW.user_id,
                                                      NEW.full_name, NEW.title, NEW.specialty, NEW.license_number);
    NEW.captured_at := now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER document_professional_snapshot_guard_trg
    BEFORE INSERT OR UPDATE OR DELETE ON document_professional_snapshot
    FOR EACH ROW EXECUTE FUNCTION document_professional_snapshot_guard();

-- 5. Harden clinic_professional without touching valid data ------------------------------------------------------------
ALTER TABLE clinic_professional ADD CONSTRAINT clinic_professional_license_not_blank
    CHECK (license_number IS NULL OR length(btrim(license_number)) > 0);
CREATE UNIQUE INDEX clinic_professional_license_active_uq
    ON clinic_professional (lower(btrim(license_number)))
    WHERE active AND license_number IS NOT NULL;

-- 6. Grants: the application role never receives DELETE ----------------------------------------------------------------
GRANT SELECT, INSERT, UPDATE ON app_user_professional_link     TO ${app_role};  -- UPDATE only closes (enforced by the trigger)
GRANT SELECT, INSERT         ON document_professional_snapshot TO ${app_role};
GRANT SELECT                 ON professional_link_cutover      TO ${app_role};
