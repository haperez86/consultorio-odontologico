package com.sonrisa.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sonrisa.support.AbstractIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Proves that V15 closes the integrity gaps found in V13/V14. The schema starts at V14 (the state already applied in
 * development); each defect is first reproduced there (inside a transaction that is rolled back) and, after migrating
 * to V15, the very same statements must be rejected. Synthetic data only.
 */
@TestPropertySource(properties = "spring.flyway.target=14")
class DocumentIntegrityV15MigrationTest extends AbstractIntegrationTest {

	private static final String HASH = "a".repeat(64);
	private static final String HASH_B = "b".repeat(64);

	@Autowired
	private Flyway flyway;
	@Autowired
	private PlatformTransactionManager transactionManager;

	private UUID user;
	private UUID patient;
	private UUID otherPatient;
	private UUID template;
	private UUID version;
	private UUID draftVersion;

	/** One defect: the action succeeds on V14 and must fail on V15 with the given message. */
	private record Defect(String name, Runnable action, String messageAfter) {
	}

	@Test
	void v15RejectsWhatV14LetThrough() {
		seed();
		assertThat(appliedVersion()).isEqualTo("14");
		TransactionTemplate tx = new TransactionTemplate(transactionManager);
		List<Defect> defects = defects();

		for (Defect defect : defects) {
			tx.executeWithoutResult(status -> {
				defect.action().run();
				status.setRollbackOnly();
			});
		}

		// Stop at V15: the guards under test belong to it, whatever later migrations exist.
		Flyway.configure().configuration(flyway.getConfiguration()).target(MigrationVersion.fromVersion("15")).load().migrate();
		assertThat(appliedVersion()).isEqualTo("15");

		List<String> notRejected = new ArrayList<>();
		for (Defect defect : defects) {
			try {
				tx.executeWithoutResult(status -> {
					defect.action().run();
					status.setRollbackOnly();
				});
				notRejected.add(defect.name() + " (accepted)");
			}
			catch (RuntimeException ex) {
				if (!String.valueOf(ex.getMessage()).contains(defect.messageAfter())) {
					notRejected.add(defect.name() + " (rejected for another reason: " + ex.getMessage() + ")");
				}
			}
		}
		assertThat(notRejected).as("defects that V15 did not close for the expected reason").isEmpty();
		assertThat(defects).hasSize(15);

		legitimateFlowStillWorks();
	}

	private List<Defect> defects() {
		List<Defect> list = new ArrayList<>();
		list.add(new Defect("participant added after the document was issued", () -> {
			UUID doc = newDocument(patient);
			issue(doc);
			participant(doc, "PATIENT", true);
		}, "only be added while the document is a draft"));
		list.add(new Defect("evidence pointing at a participant of another document", () -> {
			UUID d1 = newDocument(patient);
			UUID p1 = participant(d1, "PATIENT", true);
			issue(d1);
			UUID d2 = newDocument(patient);
			issue(d2);
			evidence(d2, p1, HASH);
		}, "signature_evidence_participant_doc_fk"));
		list.add(new Defect("two active signing links for one participant", () -> {
			UUID doc = newDocument(patient);
			UUID p = participant(doc, "PATIENT", true);
			issue(doc);
			link(doc, p, "now() + interval '1 hour'", "now()");
			link(doc, p, "now() + interval '1 hour'", "now()");
		}, "signing_link_one_active_idx"));
		list.add(new Defect("failed OTP attempts reduced back to zero", () -> {
			UUID doc = newDocument(patient);
			UUID p = participant(doc, "PATIENT", true);
			issue(doc);
			UUID link = link(doc, p, "now() + interval '1 hour'", "now()");
			jdbc.sql("UPDATE signing_link SET otp_attempts = 3 WHERE id = :id").param("id", link).update();
			jdbc.sql("UPDATE signing_link SET otp_attempts = 0 WHERE id = :id").param("id", link).update();
		}, "cannot be reduced"));
		list.add(new Defect("authorization decision recorded for another patient than the document's", () -> {
			UUID doc = newDocument(patient);
			UUID p = participant(doc, "PATIENT", true);
			issue(doc);
			jdbc.sql("INSERT INTO authorization_decision (id, patient_id, document_id, participant_id, decision_key, decision) VALUES (:id, :pa, :d, :p, 'uso_academico', 'DENY')")
					.param("id", UUID.randomUUID()).param("pa", otherPatient).param("d", doc).param("p", p).update();
		}, "authorization_decision_doc_patient_fk"));
		list.add(new Defect("completion instant rewritten after signing", () -> {
			UUID doc = signedDocument();
			jdbc.sql("UPDATE patient_document SET completed_at = completed_at + interval '1 day' WHERE id = :id")
					.param("id", doc).update();
		}, "completion instant cannot be changed"));
		list.add(new Defect("document set changed after issue", () -> {
			UUID doc = newDocument(patient);
			issue(doc);
			jdbc.sql("UPDATE patient_document SET document_set_id = :s WHERE id = :id")
					.param("s", UUID.randomUUID()).param("id", doc).update();
		}, "frozen"));
		list.add(new Defect("document inserted directly as FIRMADO", () -> {
			jdbc.sql("""
					INSERT INTO patient_document (id, patient_id, template_version_id, created_by, status, issued_by, issued_at,
					                              unsigned_pdf_sha256, final_pdf_file_id, final_pdf_sha256, completed_at)
					VALUES (:id, :p, :v, :u, 'FIRMADO', :u, now(), :h, :f, :h2, now())
					""").param("id", UUID.randomUUID()).param("p", patient).param("v", version).param("u", user)
					.param("h", HASH).param("f", storedFile()).param("h2", HASH_B).update();
		}, "empty draft"));
		list.add(new Defect("FIRMADO with a required participant still pending", () -> {
			UUID doc = newDocument(patient);
			participant(doc, "PATIENT", true);
			issue(doc);
			jdbc.sql("UPDATE patient_document SET status = 'FIRMADO', final_pdf_file_id = :f, final_pdf_sha256 = :h, completed_at = now() WHERE id = :id")
					.param("f", storedFile()).param("h", HASH_B).param("id", doc).update();
		}, "every required participant has signed"));
		list.add(new Defect("superseding pointer set without the SUPERADO state", () -> {
			UUID a = newDocument(patient);
			issue(a);
			UUID b = newDocument(patient);
			jdbc.sql("UPDATE patient_document SET superseded_by = :b WHERE id = :a").param("b", b).param("a", a).update();
		}, "patient_document_superseded_link"));
		list.add(new Defect("participant data rewritten after the document was issued", () -> {
			UUID doc = newDocument(patient);
			UUID p = participant(doc, "PATIENT", true);
			issue(doc);
			jdbc.sql("UPDATE document_participant SET full_name = 'Otra persona' WHERE id = :id").param("id", p).update();
		}, "fixed once the document is issued"));
		list.add(new Defect("evidence for a PDF other than the issued one", () -> {
			UUID doc = newDocument(patient);
			UUID p = participant(doc, "PATIENT", true);
			issue(doc);
			evidence(doc, p, HASH_B);
		}, "issued PDF"));
		list.add(new Defect("expired signing link marked as used", () -> {
			UUID doc = newDocument(patient);
			UUID p = participant(doc, "PATIENT", true);
			issue(doc);
			UUID link = link(doc, p, "now() - interval '1 hour'", "now() - interval '2 hours'");
			jdbc.sql("UPDATE signing_link SET status = 'USED', used_at = now() WHERE id = :id").param("id", link).update();
		}, "expired link cannot be used"));
		list.add(new Defect("participant marked as signed without recorded evidence", () -> {
			UUID doc = newDocument(patient);
			UUID p = participant(doc, "PATIENT", true);
			issue(doc);
			jdbc.sql("UPDATE document_participant SET status = 'SIGNED', decided_at = now() WHERE id = :id").param("id", p).update();
		}, "needs its evidence recorded first"));
		list.add(new Defect("document created from a template version that is not current", () -> {
			jdbc.sql("INSERT INTO patient_document (id, patient_id, template_version_id, created_by) VALUES (:id, :p, :v, :u)")
					.param("id", UUID.randomUUID()).param("p", patient).param("v", draftVersion).param("u", user).update();
		}, "current template version"));
		return list;
	}

	/** The normal path still works after V15: draft, participants, issue, link, evidence, signature, FIRMADO, annulment. */
	private void legitimateFlowStillWorks() {
		draftFieldsCanBeRemovedButReviewedOnesCannot();
		UUID doc = newDocument(patient);
		UUID signer = participant(doc, "PATIENT", true);
		participant(doc, "WITNESS", false);
		issue(doc);
		UUID link = link(doc, signer, "now() + interval '1 hour'", "now()");
		jdbc.sql("UPDATE signing_link SET otp_attempts = 1 WHERE id = :id").param("id", link).update();
		jdbc.sql("UPDATE signing_link SET status = 'USED', used_at = now() WHERE id = :id").param("id", link).update();
		evidence(doc, signer, HASH);
		jdbc.sql("UPDATE document_participant SET status = 'SIGNED', decided_at = now() WHERE id = :id").param("id", signer).update();
		jdbc.sql("UPDATE patient_document SET status = 'FIRMADO', final_pdf_file_id = :f, final_pdf_sha256 = :h, completed_at = now() WHERE id = :id")
				.param("f", storedFile()).param("h", HASH_B).param("id", doc).update();
		jdbc.sql("UPDATE patient_document SET status = 'ANULADO', annulled_by = :u, annulled_at = now(), annul_reason = 'Motivo sintetico' WHERE id = :id")
				.param("u", user).param("id", doc).update();
		assertThat(jdbc.sql("SELECT status FROM patient_document WHERE id = :id").param("id", doc).query(String.class).single())
				.isEqualTo("ANULADO");
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET annul_reason = 'Cambio' WHERE id = :id").param("id", doc).update())
				.hasMessageContaining("annulled");
	}

	/** DELETE is granted by V15 for draft editing; the draft-only trigger still protects reviewed versions. */
	private void draftFieldsCanBeRemovedButReviewedOnesCannot() {
		UUID field = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template_field (id, version_id, field_key, label, field_type, source, position) VALUES (:id, :v, 'campo', 'Campo', 'TEXT', 'MANUAL', 0)")
				.param("id", field).param("v", draftVersion).update();
		assertThat(jdbc.sql("DELETE FROM document_template_field WHERE id = :id").param("id", field).update()).isEqualTo(1);
		jdbc.sql("INSERT INTO document_template_field (id, version_id, field_key, label, field_type, source, position) VALUES (:id, :v, 'campo', 'Campo', 'TEXT', 'MANUAL', 0)")
				.param("id", field).param("v", draftVersion).update();
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", draftVersion).update();
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM document_template_field WHERE id = :id").param("id", field).update())
				.hasMessageContaining("DRAFT");
	}

	// ---- fixtures -------------------------------------------------------------------------------------------------

	private String appliedVersion() {
		return jdbc.sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1")
				.query(String.class).single();
	}

	private void seed() {
		user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		patient = newPatient();
		otherPatient = newPatient();
		template = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, 'Plantilla sintetica', 'PROCEDURE_CONSENT', :u)")
				.param("id", template).param("c", "SYNTH_" + template.toString().substring(0, 8).toUpperCase().replace("-", ""))
				.param("u", user).update();
		version = newVersion(1);
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", version).update();
		jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
				.param("u", user).param("id", version).update();
		draftVersion = newVersion(2);
	}

	private UUID newPatient() {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name,
				                     name_key, search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01',
				        '3000000000', :u)
				""").param("id", id).param("n", "S" + id.toString().substring(0, 8)).param("u", user).update();
		return id;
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

	private UUID newDocument(UUID forPatient) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO patient_document (id, patient_id, template_version_id, created_by, field_values) VALUES (:id, :p, :v, :u, '{\"a\":1}'::jsonb)")
				.param("id", id).param("p", forPatient).param("v", version).param("u", user).update();
		return id;
	}

	private void issue(UUID doc) {
		jdbc.sql("UPDATE patient_document SET status = 'PENDIENTE_FIRMA', issued_by = :u, issued_at = now(), unsigned_pdf_sha256 = :h WHERE id = :id")
				.param("u", user).param("h", HASH).param("id", doc).update();
	}

	private int nextPosition = 0;

	private UUID participant(UUID doc, String role, boolean required) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_participant (id, document_id, role, full_name, required, position) VALUES (:id, :d, :r, 'Firmante sintetico', :req, :pos)")
				.param("id", id).param("d", doc).param("r", role).param("req", required).param("pos", nextPosition++).update();
		return id;
	}

	private void evidence(UUID doc, UUID participant, String documentHash) {
		jdbc.sql("""
				INSERT INTO signature_evidence (id, document_id, participant_id, method, acting_as, signer_name, identity_verification,
				                               read_complete, accepted_statements, document_sha256)
				VALUES (:id, :d, :p, 'IN_PERSON', 'SELF', 'Firmante sintetico', 'STAFF_ID_CHECK', true, '["declaracion"]'::jsonb, :h)
				""").param("id", UUID.randomUUID()).param("d", doc).param("p", participant).param("h", documentHash).update();
	}

	private UUID link(UUID doc, UUID participant, String expiresAt, String createdAt) {
		UUID id = UUID.randomUUID();
		String token = (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "").substring(0, 64);
		jdbc.sql("INSERT INTO signing_link (id, document_id, participant_id, token_hash, created_by, created_at, expires_at) VALUES (:id, :d, :p, :t, :u, "
				+ createdAt + ", " + expiresAt + ")")
				.param("id", id).param("d", doc).param("p", participant).param("t", token).param("u", user).update();
		return id;
	}

	private UUID signedDocument() {
		UUID doc = newDocument(patient);
		UUID p = participant(doc, "PATIENT", true);
		issue(doc);
		evidence(doc, p, HASH);
		jdbc.sql("UPDATE document_participant SET status = 'SIGNED', decided_at = now() WHERE id = :id").param("id", p).update();
		jdbc.sql("UPDATE patient_document SET status = 'FIRMADO', final_pdf_file_id = :f, final_pdf_sha256 = :h, completed_at = now() WHERE id = :id")
				.param("f", storedFile()).param("h", HASH_B).param("id", doc).update();
		return doc;
	}
}
