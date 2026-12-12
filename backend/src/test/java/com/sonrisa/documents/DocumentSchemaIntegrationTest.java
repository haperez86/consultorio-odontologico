package com.sonrisa.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sonrisa.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Database guarantees of the document model (V13/V14): immutability, state machine, append-only evidence. */
class DocumentSchemaIntegrationTest extends AbstractIntegrationTest {

	private static final String HASH = "a".repeat(64);
	private static final String HASH_B = "b".repeat(64);

	private UUID user;
	private UUID patient;
	private UUID template;
	private UUID version;

	@BeforeEach
	void seed() {
		user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		patient = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name,
				                     name_key, search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01',
				        '3000000000', :u)
				""").param("id", patient).param("n", "S" + patient.toString().substring(0, 8)).param("u", user).update();
		template = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, 'Plantilla sintetica', 'PROCEDURE_CONSENT', :u)")
				.param("id", template).param("c", "SYNTH_" + template.toString().substring(0, 8).toUpperCase().replace("-", ""))
				.param("u", user).update();
		version = newVersion(1);
	}

	private UUID storedFile() {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO stored_file (id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by)
				VALUES (:id, :k, 'sintetico.bin', 'application/octet-stream', 10, :h, 'CONSENT_TEMPLATE', :u)
				""").param("id", id).param("k", UUID.randomUUID()).param("h", HASH).param("u", user).update();
		return id;
	}

	private UUID newVersion(int number) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO document_template_version (id, template_id, version_no, original_file_id, original_sha256,
				                                       content, content_sha256, uploaded_by)
				VALUES (:id, :t, :n, :f, :h, '{"blocks":[]}'::jsonb, :h, :u)
				""").param("id", id).param("t", template).param("n", number).param("f", storedFile()).param("h", HASH)
				.param("u", user).update();
		return id;
	}

	private void approve(UUID versionId) {
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", versionId).update();
		jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
				.param("u", user).param("id", versionId).update();
	}

	private UUID newDocument() {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO patient_document (id, patient_id, template_version_id, created_by, field_values) VALUES (:id, :p, :v, :u, '{\"a\":1}'::jsonb)")
				.param("id", id).param("p", patient).param("v", version).param("u", user).update();
		return id;
	}

	private void issue(UUID doc) {
		jdbc.sql("UPDATE patient_document SET status = 'PENDIENTE_FIRMA', issued_by = :u, issued_at = now(), unsigned_pdf_sha256 = :h WHERE id = :id")
				.param("u", user).param("h", HASH).param("id", doc).update();
	}

	private UUID participant(UUID doc, String role) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_participant (id, document_id, role, full_name, required, position) VALUES (:id, :d, :r, 'Firmante sintetico', true, 0)")
				.param("id", id).param("d", doc).param("r", role).update();
		return id;
	}


	/** Records the evidence for the participant and marks it as signed (the order V15 requires). */
	private void sign(UUID doc, UUID participant) {
		jdbc.sql("""
				INSERT INTO signature_evidence (id, document_id, participant_id, method, acting_as, signer_name, identity_verification,
				                               read_complete, accepted_statements, document_sha256)
				VALUES (:id, :d, :p, 'IN_PERSON', 'SELF', 'Firmante sintetico', 'STAFF_ID_CHECK', true, '["declaracion"]'::jsonb, :h)
				""").param("id", UUID.randomUUID()).param("d", doc).param("p", participant).param("h", HASH).update();
		jdbc.sql("UPDATE document_participant SET status = 'SIGNED', decided_at = now() WHERE id = :id").param("id", participant).update();
	}

	@Test
	void versionContentIsImmutableAndOnlyOneVersionIsCurrent() {
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_version SET content = '{\"blocks\":[1]}'::jsonb WHERE id = :id")
				.param("id", version).update()).hasMessageContaining("immutable");
		approve(version);
		UUID second = newVersion(2);
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", second).update();
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
				.param("u", user).param("id", second).update()).isInstanceOf(Exception.class);
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM document_template_version WHERE id = :id").param("id", version).update())
				.hasMessageContaining("never deleted");
	}

	@Test
	void currentRequiresApprovalAndSkippingReviewIsRejected() {
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
				.param("u", user).param("id", version).update()).hasMessageContaining("not allowed");
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", version).update();
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_version SET status = 'CURRENT' WHERE id = :id")
				.param("id", version).update()).isInstanceOf(Exception.class);
	}

	@Test
	void fieldsAreEditableOnlyWhileTheVersionIsADraft() {
		jdbc.sql("INSERT INTO document_template_field (id, version_id, field_key, label, field_type, source, position) VALUES (:id, :v, 'diente', 'Diente', 'TEXT', 'MANUAL', 0)")
				.param("id", UUID.randomUUID()).param("v", version).update();
		approve(version);
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO document_template_field (id, version_id, field_key, label, field_type, source, position) VALUES (:id, :v, 'otro', 'Otro', 'TEXT', 'MANUAL', 1)")
				.param("id", UUID.randomUUID()).param("v", version).update()).hasMessageContaining("DRAFT");
	}

	@Test
	void issuedDocumentIsFrozenAndTransitionsFollowTheStateMachine() {
		approve(version);
		UUID doc = newDocument();
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET status = 'FIRMADO' WHERE id = :id").param("id", doc).update())
				.isInstanceOf(Exception.class);
		issue(doc);
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET field_values = '{\"a\":2}'::jsonb WHERE id = :id").param("id", doc).update())
				.hasMessageContaining("frozen");
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET status = 'BORRADOR' WHERE id = :id").param("id", doc).update())
				.hasMessageContaining("not allowed");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM patient_document WHERE id = :id").param("id", doc).update())
				.hasMessageContaining("never deleted");
	}

	@Test
	void signedDocumentNeedsAHashAndCanOnlyBeAnnulledWithReason() {
		approve(version);
		UUID doc = newDocument();
		UUID signer = participant(doc, "PATIENT");
		issue(doc);
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET status = 'FIRMADO' WHERE id = :id").param("id", doc).update())
				.isInstanceOf(Exception.class);
		sign(doc, signer);
		jdbc.sql("UPDATE patient_document SET status = 'FIRMADO', final_pdf_file_id = :f, final_pdf_sha256 = :h, completed_at = now() WHERE id = :id")
				.param("f", storedFile()).param("h", HASH_B).param("id", doc).update();
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET final_pdf_sha256 = :h WHERE id = :id").param("h", HASH).param("id", doc).update())
				.hasMessageContaining("cannot be replaced");
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET status = 'ANULADO', annulled_by = :u, annulled_at = now() WHERE id = :id")
				.param("u", user).param("id", doc).update()).isInstanceOf(Exception.class);
		jdbc.sql("UPDATE patient_document SET status = 'ANULADO', annulled_by = :u, annulled_at = now(), annul_reason = 'Motivo sintetico' WHERE id = :id")
				.param("u", user).param("id", doc).update();
		assertThat(jdbc.sql("SELECT status FROM patient_document WHERE id = :id").param("id", doc).query(String.class).single())
				.isEqualTo("ANULADO");
	}

	@Test
	void aParticipantSignsOnceAndEvidenceIsAppendOnly() {
		approve(version);
		UUID doc = newDocument();
		UUID p = participant(doc, "PATIENT");
		UUID witness = participant(doc, "WITNESS");
		issue(doc);
		sign(doc, p);
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO signature_evidence (id, document_id, participant_id, method, acting_as, signer_name, identity_verification,
				                               read_complete, accepted_statements, document_sha256)
				VALUES (:id, :d, :p, 'REMOTE', 'SELF', 'Otro', 'OTP_REGISTERED_CONTACT', true, '["x"]'::jsonb, :h)
				""").param("id", UUID.randomUUID()).param("d", doc).param("p", p).param("h", HASH).update())
				.isInstanceOf(Exception.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE signature_evidence SET signer_name = 'Alterado' WHERE participant_id = :p").param("p", p).update())
				.hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_participant SET status = 'REJECTED' WHERE id = :id").param("id", p).update())
				.hasMessageContaining("cannot be changed");
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO signature_evidence (id, document_id, participant_id, method, acting_as, signer_name, identity_verification,
				                               read_complete, accepted_statements, document_sha256)
				VALUES (:id, :d, :p, 'IN_PERSON', 'SELF', 'X', 'STAFF_ID_CHECK', false, '["x"]'::jsonb, :h)
				""").param("id", UUID.randomUUID()).param("d", doc).param("p", witness).param("h", HASH).update())
				.isInstanceOf(Exception.class);
	}

	@Test
	void decisionsEventsAndSessionEntriesAreNeverEdited() {
		approve(version);
		UUID doc = newDocument();
		UUID p = participant(doc, "PATIENT");
		issue(doc);
		UUID decision = UUID.randomUUID();
		jdbc.sql("INSERT INTO authorization_decision (id, patient_id, document_id, participant_id, decision_key, decision) VALUES (:id, :pa, :d, :p, 'uso_academico', 'DENY')")
				.param("id", decision).param("pa", patient).param("d", doc).param("p", p).update();
		assertThatThrownBy(() -> jdbc.sql("UPDATE authorization_decision SET decision = 'AUTHORIZE' WHERE id = :id").param("id", decision).update())
				.hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO authorization_decision (id, patient_id, document_id, participant_id, decision_key, decision, replaces_id) VALUES (:id, :pa, :d, :p, 'uso_academico', 'AUTHORIZE', :r)")
				.param("id", UUID.randomUUID()).param("pa", patient).param("d", doc).param("p", p).param("r", decision).update())
				.isInstanceOf(Exception.class);
		jdbc.sql("INSERT INTO authorization_decision (id, patient_id, document_id, participant_id, decision_key, decision, replaces_id, reason) VALUES (:id, :pa, :d, :p, 'uso_academico', 'AUTHORIZE', :r, 'Cambio sintetico')")
				.param("id", UUID.randomUUID()).param("pa", patient).param("d", doc).param("p", p).param("r", decision).update();
		jdbc.sql("INSERT INTO document_event (id, document_id, event_type) VALUES (:id, :d, 'ISSUED')")
				.param("id", UUID.randomUUID()).param("d", doc).update();
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM document_event WHERE document_id = :d").param("d", doc).update())
				.hasMessageContaining("append-only");
		UUID entry = UUID.randomUUID();
		jdbc.sql("INSERT INTO session_control_entry (id, document_id, patient_id, session_date, procedure_text, tooth_code, professional_id) VALUES (:id, :d, :pa, CURRENT_DATE, 'Control sintetico', 16, :u)")
				.param("id", entry).param("d", doc).param("pa", patient).param("u", user).update();
		assertThatThrownBy(() -> jdbc.sql("UPDATE session_control_entry SET procedure_text = 'Alterado' WHERE id = :id").param("id", entry).update())
				.hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO session_control_entry (id, document_id, patient_id, session_date, procedure_text, tooth_code, professional_id) VALUES (:id, :d, :pa, CURRENT_DATE, 'x', 99, :u)")
				.param("id", UUID.randomUUID()).param("d", doc).param("pa", patient).param("u", user).update())
				.isInstanceOf(Exception.class);
	}

	@Test
	void signingLinkStoresOnlyHashesAndCannotBeReactivated() {
		approve(version);
		UUID doc = newDocument();
		UUID p = participant(doc, "PATIENT");
		issue(doc);
		UUID link = UUID.randomUUID();
		jdbc.sql("INSERT INTO signing_link (id, document_id, participant_id, token_hash, created_by, expires_at) VALUES (:id, :d, :p, :h, :u, now() + interval '1 hour')")
				.param("id", link).param("d", doc).param("p", p).param("h", HASH).param("u", user).update();
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO signing_link (id, document_id, participant_id, token_hash, created_by, expires_at) VALUES (:id, :d, :p, 'plaintext-token', :u, now() + interval '1 hour')")
				.param("id", UUID.randomUUID()).param("d", doc).param("p", p).param("u", user).update()).isInstanceOf(Exception.class);
		jdbc.sql("UPDATE signing_link SET status = 'USED', used_at = now() WHERE id = :id").param("id", link).update();
		assertThatThrownBy(() -> jdbc.sql("UPDATE signing_link SET status = 'ACTIVE' WHERE id = :id").param("id", link).update())
				.hasMessageContaining("reactivated");
	}

	@Test
	void documentPermissionsAreGrantedByLeastPrivilege() {
		assertThat(jdbc.sql("SELECT role_code FROM app_role_permission WHERE permission_code = 'document:read' ORDER BY 1")
				.query(String.class).list()).containsExactly("DENTIST");
		assertThat(jdbc.sql("SELECT role_code FROM app_role_permission WHERE permission_code = 'template:manage' ORDER BY 1")
				.query(String.class).list()).containsExactly("ADMIN", "DENTIST");
		assertThat(jdbc.sql("SELECT role_code FROM app_role_permission WHERE permission_code = 'template:approve' ORDER BY 1")
				.query(String.class).list()).containsExactly("DENTIST");
	}
}
