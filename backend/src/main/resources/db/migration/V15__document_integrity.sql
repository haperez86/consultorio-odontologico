-- Phase 3 / block B2c: integrity corrections found while reviewing V13/V14 (V13 and V14 are already applied in
-- development, so they stay untouched and every correction lives here).
--
-- NOTE ON THE LIMITS OF THESE GUARANTEES: the triggers below protect the data against application bugs and against
-- any session that does not own the objects. While the application role still owns the tables (the role separation
-- in ops/db/roles is prepared but not applied) an owner can disable or drop a trigger, so this is functional
-- protection and not a security boundary.
--
-- Signable document states (a participant may sign, a link may be used): PENDIENTE_FIRMA, ENVIADO, VISTO,
-- PARCIALMENTE_FIRMADO. Participants are added while the document is a BORRADOR.

-- 1. Composite keys: document <-> participant <-> patient always correspond ---------------------------------------
ALTER TABLE patient_document      ADD CONSTRAINT patient_document_id_patient_key  UNIQUE (id, patient_id);
ALTER TABLE document_participant  ADD CONSTRAINT document_participant_id_doc_key  UNIQUE (id, document_id);

ALTER TABLE signature_evidence ADD CONSTRAINT signature_evidence_participant_doc_fk
    FOREIGN KEY (participant_id, document_id) REFERENCES document_participant (id, document_id) ON DELETE RESTRICT;
ALTER TABLE document_event ADD CONSTRAINT document_event_participant_doc_fk
    FOREIGN KEY (participant_id, document_id) REFERENCES document_participant (id, document_id) ON DELETE RESTRICT;
ALTER TABLE signing_link ADD CONSTRAINT signing_link_participant_doc_fk
    FOREIGN KEY (participant_id, document_id) REFERENCES document_participant (id, document_id) ON DELETE RESTRICT;
ALTER TABLE authorization_decision ADD CONSTRAINT authorization_decision_participant_doc_fk
    FOREIGN KEY (participant_id, document_id) REFERENCES document_participant (id, document_id) ON DELETE RESTRICT;
ALTER TABLE authorization_decision ADD CONSTRAINT authorization_decision_doc_patient_fk
    FOREIGN KEY (document_id, patient_id) REFERENCES patient_document (id, patient_id) ON DELETE RESTRICT;
ALTER TABLE session_control_entry ADD CONSTRAINT session_control_doc_patient_fk
    FOREIGN KEY (document_id, patient_id) REFERENCES patient_document (id, patient_id) ON DELETE RESTRICT;

-- The encounter and the treatment item of a document belong to the same clinical record (F2 keys (id, record_id)).
ALTER TABLE patient_document ADD CONSTRAINT patient_document_encounter_record_fk
    FOREIGN KEY (encounter_id, record_id) REFERENCES clinical_encounter (id, record_id) ON DELETE RESTRICT;
ALTER TABLE patient_document ADD CONSTRAINT patient_document_item_record_fk
    FOREIGN KEY (treatment_item_id, record_id) REFERENCES treatment_item (id, record_id) ON DELETE RESTRICT;
ALTER TABLE patient_document ADD CONSTRAINT patient_document_clinical_link
    CHECK (record_id IS NOT NULL OR (encounter_id IS NULL AND treatment_item_id IS NULL));

-- 2. patient_document: field-level rules -----------------------------------------------------------------------------
ALTER TABLE patient_document ADD CONSTRAINT patient_document_annulment_fields
    CHECK (status = 'ANULADO' OR (annulled_by IS NULL AND annulled_at IS NULL AND annul_reason IS NULL));
ALTER TABLE patient_document ADD CONSTRAINT patient_document_superseded_link
    CHECK ((status = 'SUPERADO') = (superseded_by IS NOT NULL) AND superseded_by IS DISTINCT FROM id);
ALTER TABLE patient_document ADD CONSTRAINT patient_document_completed_state
    CHECK (completed_at IS NULL OR status IN ('FIRMADO', 'ANULADO'));

CREATE OR REPLACE FUNCTION patient_document_guard() RETURNS trigger AS $$
DECLARE
    v_version_status varchar(15);
    v_other_patient  uuid;
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'patient documents are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;

    IF TG_OP = 'INSERT' THEN
        -- A document is always born as a draft of an approved (CURRENT) template version, with nothing else filled in.
        IF NEW.status <> 'BORRADOR' OR NEW.issued_by IS NOT NULL OR NEW.issued_at IS NOT NULL
           OR NEW.unsigned_pdf_file_id IS NOT NULL OR NEW.unsigned_pdf_sha256 IS NOT NULL
           OR NEW.final_pdf_file_id IS NOT NULL OR NEW.final_pdf_sha256 IS NOT NULL
           OR NEW.completed_at IS NOT NULL OR NEW.superseded_by IS NOT NULL OR NEW.annulled_at IS NOT NULL THEN
            RAISE EXCEPTION 'a document must be created as an empty draft' USING ERRCODE = 'restrict_violation';
        END IF;
        SELECT status INTO v_version_status FROM document_template_version WHERE id = NEW.template_version_id;
        IF v_version_status IS DISTINCT FROM 'CURRENT' THEN
            RAISE EXCEPTION 'documents are issued only from the current template version' USING ERRCODE = 'restrict_violation';
        END IF;
        IF NEW.record_id IS NOT NULL
           AND NOT EXISTS (SELECT 1 FROM clinical_record r WHERE r.id = NEW.record_id AND r.patient_id = NEW.patient_id) THEN
            RAISE EXCEPTION 'the clinical record does not belong to the patient' USING ERRCODE = 'restrict_violation';
        END IF;
        RETURN NEW;
    END IF;

    IF NEW.patient_id <> OLD.patient_id OR NEW.template_version_id <> OLD.template_version_id
       OR NEW.record_id IS DISTINCT FROM OLD.record_id OR NEW.created_by <> OLD.created_by
       OR NEW.created_at <> OLD.created_at THEN
        RAISE EXCEPTION 'identity of a patient document cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    -- Once issued, the content snapshot, the clinical links and the unsigned PDF are frozen (v1.1 FL-12).
    IF OLD.status <> 'BORRADOR' AND (NEW.field_values::text <> OLD.field_values::text
       OR NEW.unsigned_pdf_sha256 IS DISTINCT FROM OLD.unsigned_pdf_sha256
       OR NEW.unsigned_pdf_file_id IS DISTINCT FROM OLD.unsigned_pdf_file_id
       OR NEW.issued_at IS DISTINCT FROM OLD.issued_at OR NEW.issued_by IS DISTINCT FROM OLD.issued_by
       OR NEW.encounter_id IS DISTINCT FROM OLD.encounter_id
       OR NEW.treatment_item_id IS DISTINCT FROM OLD.treatment_item_id
       OR NEW.document_set_id IS DISTINCT FROM OLD.document_set_id) THEN
        RAISE EXCEPTION 'an issued document is frozen' USING ERRCODE = 'restrict_violation';
    END IF;
    -- The final PDF can be attached once; the completion instant is set once, when the document becomes FIRMADO.
    IF OLD.final_pdf_sha256 IS NOT NULL AND (NEW.final_pdf_sha256 IS DISTINCT FROM OLD.final_pdf_sha256
       OR NEW.final_pdf_file_id IS DISTINCT FROM OLD.final_pdf_file_id) THEN
        RAISE EXCEPTION 'the signed PDF cannot be replaced' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.completed_at IS NOT NULL AND NEW.completed_at IS DISTINCT FROM OLD.completed_at THEN
        RAISE EXCEPTION 'the completion instant cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.completed_at IS NULL AND NEW.completed_at IS NOT NULL AND NEW.status <> 'FIRMADO' THEN
        RAISE EXCEPTION 'the completion instant is set only when the document becomes FIRMADO' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.superseded_by IS NOT NULL AND NEW.superseded_by IS DISTINCT FROM OLD.superseded_by THEN
        RAISE EXCEPTION 'the superseding document cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.superseded_by IS NOT NULL AND NEW.superseded_by IS DISTINCT FROM OLD.superseded_by THEN
        SELECT patient_id INTO v_other_patient FROM patient_document WHERE id = NEW.superseded_by;
        IF v_other_patient IS DISTINCT FROM NEW.patient_id THEN
            RAISE EXCEPTION 'the superseding document must belong to the same patient' USING ERRCODE = 'restrict_violation';
        END IF;
    END IF;
    IF OLD.status = 'ANULADO' THEN
        RAISE EXCEPTION 'an annulled document cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.status <> OLD.status AND NOT (
           (OLD.status = 'BORRADOR'             AND NEW.status IN ('PENDIENTE_FIRMA', 'ANULADO'))
        OR (OLD.status = 'PENDIENTE_FIRMA'      AND NEW.status IN ('ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO', 'FIRMADO',
                                                                   'RECHAZADO', 'EXPIRADO', 'ANULADO', 'SUPERADO'))
        OR (OLD.status = 'ENVIADO'              AND NEW.status IN ('VISTO', 'PARCIALMENTE_FIRMADO', 'FIRMADO',
                                                                   'RECHAZADO', 'EXPIRADO', 'ANULADO'))
        OR (OLD.status = 'VISTO'                AND NEW.status IN ('PARCIALMENTE_FIRMADO', 'FIRMADO', 'RECHAZADO',
                                                                   'EXPIRADO', 'ANULADO'))
        OR (OLD.status = 'PARCIALMENTE_FIRMADO' AND NEW.status IN ('FIRMADO', 'RECHAZADO', 'EXPIRADO', 'ANULADO', 'SUPERADO'))
        OR (OLD.status = 'FIRMADO'              AND NEW.status = 'ANULADO')) THEN
        RAISE EXCEPTION 'document transition % -> % is not allowed', OLD.status, NEW.status
            USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.status IN ('RECHAZADO', 'EXPIRADO', 'SUPERADO') AND NEW.status <> OLD.status THEN
        RAISE EXCEPTION 'document in state % is final', OLD.status USING ERRCODE = 'restrict_violation';
    END IF;
    -- The signature states must agree with the participants (the participant rows are updated first).
    IF NEW.status <> OLD.status AND NEW.status = 'FIRMADO' THEN
        IF NOT EXISTS (SELECT 1 FROM document_participant WHERE document_id = NEW.id)
           OR EXISTS (SELECT 1 FROM document_participant WHERE document_id = NEW.id AND required AND status <> 'SIGNED') THEN
            RAISE EXCEPTION 'a document is FIRMADO only when every required participant has signed'
                USING ERRCODE = 'restrict_violation';
        END IF;
    END IF;
    IF NEW.status <> OLD.status AND NEW.status = 'PARCIALMENTE_FIRMADO' THEN
        IF NOT EXISTS (SELECT 1 FROM document_participant WHERE document_id = NEW.id AND status = 'SIGNED') THEN
            RAISE EXCEPTION 'PARCIALMENTE_FIRMADO needs at least one signature' USING ERRCODE = 'restrict_violation';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- 3. document_participant: participants are fixed once the document is issued -----------------------------------------
CREATE OR REPLACE FUNCTION document_participant_guard() RETURNS trigger AS $$
DECLARE
    v_doc_status  varchar(20);
    v_doc_patient uuid;
    v_rep_patient uuid;
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'participants are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT status, patient_id INTO v_doc_status, v_doc_patient FROM patient_document WHERE id = NEW.document_id;
    IF TG_OP = 'INSERT' THEN
        IF v_doc_status IS DISTINCT FROM 'BORRADOR' THEN
            RAISE EXCEPTION 'participants can only be added while the document is a draft' USING ERRCODE = 'restrict_violation';
        END IF;
        IF NEW.status <> 'PENDING' THEN
            RAISE EXCEPTION 'a participant is created pending' USING ERRCODE = 'restrict_violation';
        END IF;
    ELSE
        IF OLD.status <> 'PENDING' THEN
            RAISE EXCEPTION 'a recorded decision of a participant cannot be changed' USING ERRCODE = 'restrict_violation';
        END IF;
        IF NEW.document_id <> OLD.document_id OR NEW.role <> OLD.role OR NEW.required <> OLD.required THEN
            RAISE EXCEPTION 'participant identity cannot be changed' USING ERRCODE = 'restrict_violation';
        END IF;
        IF v_doc_status <> 'BORRADOR' AND (NEW.full_name <> OLD.full_name
           OR NEW.document_type IS DISTINCT FROM OLD.document_type OR NEW.document_number IS DISTINCT FROM OLD.document_number
           OR NEW.relationship IS DISTINCT FROM OLD.relationship OR NEW.representative_id IS DISTINCT FROM OLD.representative_id
           OR NEW.user_id IS DISTINCT FROM OLD.user_id OR NEW.position <> OLD.position) THEN
            RAISE EXCEPTION 'participants are fixed once the document is issued' USING ERRCODE = 'restrict_violation';
        END IF;
        IF NEW.status <> OLD.status THEN
            IF v_doc_status NOT IN ('PENDIENTE_FIRMA', 'ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO') THEN
                RAISE EXCEPTION 'a participant decides only while the document is open for signature'
                    USING ERRCODE = 'restrict_violation';
            END IF;
            IF NEW.status = 'SIGNED' AND NOT EXISTS (SELECT 1 FROM signature_evidence WHERE participant_id = NEW.id) THEN
                RAISE EXCEPTION 'a signature needs its evidence recorded first' USING ERRCODE = 'restrict_violation';
            END IF;
        END IF;
    END IF;
    IF NEW.representative_id IS NOT NULL THEN
        SELECT patient_id INTO v_rep_patient FROM patient_representative WHERE id = NEW.representative_id;
        IF v_rep_patient IS DISTINCT FROM v_doc_patient THEN
            RAISE EXCEPTION 'the representative does not belong to the patient of the document'
                USING ERRCODE = 'restrict_violation';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
DROP TRIGGER document_participant_guard_trg ON document_participant;
CREATE TRIGGER document_participant_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON document_participant
    FOR EACH ROW EXECUTE FUNCTION document_participant_guard();

-- 4. signature_evidence: evidence is recorded for the exact PDF that was issued, while the document is open ------------
CREATE FUNCTION signature_evidence_insert_guard() RETURNS trigger AS $$
DECLARE
    v_status varchar(20);
    v_hash   char(64);
    v_p_status varchar(10);
BEGIN
    SELECT status, unsigned_pdf_sha256 INTO v_status, v_hash FROM patient_document WHERE id = NEW.document_id;
    IF v_status NOT IN ('PENDIENTE_FIRMA', 'ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO') THEN
        RAISE EXCEPTION 'evidence can only be recorded while the document is open for signature' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.document_sha256 <> v_hash THEN
        RAISE EXCEPTION 'the evidence must refer to the issued PDF of the document' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT status INTO v_p_status FROM document_participant WHERE id = NEW.participant_id;
    IF v_p_status IS DISTINCT FROM 'PENDING' THEN
        RAISE EXCEPTION 'the participant has already decided' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER signature_evidence_insert_guard_trg BEFORE INSERT ON signature_evidence
    FOR EACH ROW EXECUTE FUNCTION signature_evidence_insert_guard();

-- 5. signing_link: one active link per participant, failed OTP attempts only grow, no use after expiry ----------------
-- otp_attempts counts FAILED attempts; the link is revoked when they reach max_attempts and is never usable then.
ALTER TABLE signing_link ADD CONSTRAINT signing_link_used_consistent CHECK ((status = 'USED') = (used_at IS NOT NULL));
ALTER TABLE signing_link ADD CONSTRAINT signing_link_attempts_bound CHECK (otp_attempts <= max_attempts);
CREATE UNIQUE INDEX signing_link_one_active_idx ON signing_link (participant_id) WHERE status = 'ACTIVE';

CREATE OR REPLACE FUNCTION signing_link_guard() RETURNS trigger AS $$
DECLARE
    v_doc_status varchar(20);
    v_p_status   varchar(10);
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'signing links are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT status INTO v_doc_status FROM patient_document WHERE id = NEW.document_id;
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'ACTIVE' OR NEW.otp_attempts <> 0 OR NEW.used_at IS NOT NULL THEN
            RAISE EXCEPTION 'a signing link is created active, unused and without attempts' USING ERRCODE = 'restrict_violation';
        END IF;
        IF v_doc_status NOT IN ('PENDIENTE_FIRMA', 'ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO') THEN
            RAISE EXCEPTION 'links are created only while the document is open for signature' USING ERRCODE = 'restrict_violation';
        END IF;
        SELECT status INTO v_p_status FROM document_participant WHERE id = NEW.participant_id;
        IF v_p_status IS DISTINCT FROM 'PENDING' THEN
            RAISE EXCEPTION 'the participant has already decided' USING ERRCODE = 'restrict_violation';
        END IF;
        RETURN NEW;
    END IF;
    IF NEW.token_hash <> OLD.token_hash OR NEW.document_id <> OLD.document_id OR NEW.participant_id <> OLD.participant_id
       OR NEW.expires_at <> OLD.expires_at OR NEW.otp_hash IS DISTINCT FROM OLD.otp_hash
       OR NEW.max_attempts <> OLD.max_attempts OR NEW.delivery <> OLD.delivery
       OR NEW.created_by <> OLD.created_by OR NEW.created_at <> OLD.created_at THEN
        RAISE EXCEPTION 'link identity, secrets and expiry cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.status <> 'ACTIVE' THEN
        IF NEW.status <> OLD.status OR NEW.used_at IS DISTINCT FROM OLD.used_at OR NEW.otp_attempts <> OLD.otp_attempts THEN
            RAISE EXCEPTION 'a used, expired or revoked link cannot be reactivated' USING ERRCODE = 'restrict_violation';
        END IF;
        RETURN NEW;
    END IF;
    IF NEW.otp_attempts < OLD.otp_attempts THEN
        RAISE EXCEPTION 'failed OTP attempts cannot be reduced' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.status = 'USED' THEN
        IF clock_timestamp() > NEW.expires_at THEN
            RAISE EXCEPTION 'an expired link cannot be used' USING ERRCODE = 'restrict_violation';
        END IF;
        IF NEW.otp_attempts >= NEW.max_attempts THEN
            RAISE EXCEPTION 'a link without attempts left cannot be used' USING ERRCODE = 'restrict_violation';
        END IF;
        IF v_doc_status NOT IN ('PENDIENTE_FIRMA', 'ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO') THEN
            RAISE EXCEPTION 'the document is no longer open for signature' USING ERRCODE = 'restrict_violation';
        END IF;
    ELSIF NEW.status = 'EXPIRED' AND clock_timestamp() < NEW.expires_at THEN
        RAISE EXCEPTION 'a link expires only after its expiry instant' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
DROP TRIGGER signing_link_guard_trg ON signing_link;
CREATE TRIGGER signing_link_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON signing_link
    FOR EACH ROW EXECUTE FUNCTION signing_link_guard();

-- 6. session_control_entry: the encounter belongs to the patient; a correction stays in the same document -----------
CREATE FUNCTION session_control_entry_insert_guard() RETURNS trigger AS $$
BEGIN
    IF NEW.encounter_id IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM clinical_encounter e JOIN clinical_record r ON r.id = e.record_id
         WHERE e.id = NEW.encounter_id AND r.patient_id = NEW.patient_id) THEN
        RAISE EXCEPTION 'the encounter does not belong to the patient' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.corrects_id IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM session_control_entry c WHERE c.id = NEW.corrects_id AND c.document_id = NEW.document_id) THEN
        RAISE EXCEPTION 'a correction must refer to an entry of the same document' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER session_control_entry_insert_guard_trg BEFORE INSERT ON session_control_entry
    FOR EACH ROW EXECUTE FUNCTION session_control_entry_insert_guard();

-- 7. Draft editing of fields and signer roles needs DELETE; document_template_draft_only() rejects it unless the
-- version is still a DRAFT, so approved versions stay untouched. -----------------------------------------------------
GRANT DELETE ON document_template_field, document_template_role TO ${app_role};
