package com.sonrisa.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.sonrisa.documents.professional.ProfessionalSnapshots;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.support.AbstractIntegrationTest;

/**
 * Migration from V15 to V16 on a schema that already holds data. Documents issued before V16 stay exactly as they were
 * (no snapshot, no hash recomputed), and the preconditions of V16 fail loudly and atomically. Synthetic data only.
 */
@TestPropertySource(properties = { "spring.flyway.target=15", "sonrisa.test.real-professionals=true" })
// Each test migrates its own schema from V15: a fresh context (and schema) per test method.
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ProfessionalLinkV16MigrationTest extends AbstractIntegrationTest {

	private static final String HASH = "a".repeat(64);

	@Autowired
	private Flyway flyway;
	@Autowired
	private ProfessionalSnapshots snapshots;

	private UUID dentist;
	private UUID historicalPending;
	private UUID historicalDraft;
	private UUID version;
	private UUID patient;

	private void migrateToLatest() {
		Flyway.configure().configuration(flyway.getConfiguration()).target(MigrationVersion.fromVersion("16")).load().migrate();
	}

	private String appliedVersion() {
		return jdbc.sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1")
				.query(String.class).single();
	}

	private boolean exists(String relation) {
		return jdbc.sql("SELECT to_regclass(:r) IS NOT NULL").param("r", relation).query(Boolean.class).single();
	}

	private String fingerprintOfDocuments() {
		return jdbc.sql("SELECT coalesce(md5(string_agg(t::text, '|' ORDER BY id)), '') FROM patient_document t").query(String.class).single();
	}

	private UUID professional(String license, boolean active) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinic_professional (id, full_name, license_number, active) VALUES (:id, 'Profesional Sintetico', :l, :a)")
				.param("id", id).param("l", license).param("a", active).update();
		return id;
	}

	private void seedHistory() {
		dentist = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		UUID template = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, 'Plantilla sintetica', 'PROCEDURE_CONSENT', :u)")
				.param("id", template).param("c", "HIS_" + template.toString().substring(0, 8).toUpperCase()).param("u", dentist).update();
		UUID file = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO stored_file (id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by)
				VALUES (:id, :k, 'sintetico.bin', 'application/octet-stream', 10, :h, 'CONSENT_TEMPLATE', :u)""")
				.param("id", file).param("k", UUID.randomUUID()).param("h", HASH).param("u", dentist).update();
		version = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO document_template_version (id, template_id, version_no, original_file_id, original_sha256, content, content_sha256, uploaded_by)
				VALUES (:id, :t, 1, :f, :h, '{"blocks":[]}'::jsonb, :h, :u)""").param("id", version).param("t", template).param("f", file)
				.param("h", HASH).param("u", dentist).update();
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", version).update();
		jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
				.param("u", dentist).param("id", version).update();
		patient = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name, name_key,
				                     search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01', '3000000000', :u)""")
				.param("id", patient).param("n", "H" + patient.toString().substring(0, 8)).param("u", dentist).update();
		historicalPending = document(true);
		historicalDraft = document(false);
	}

	private int position;

	private UUID document(boolean issue) {
		UUID doc = UUID.randomUUID();
		jdbc.sql("INSERT INTO patient_document (id, patient_id, template_version_id, created_by, field_values) VALUES (:id, :p, :v, :u, '{\"a\":1}'::jsonb)")
				.param("id", doc).param("p", patient).param("v", version).param("u", dentist).update();
		jdbc.sql("INSERT INTO document_participant (id, document_id, role, full_name, user_id, required, position) VALUES (:id, :d, 'DENTIST', 'Profesional', :u, true, :pos)")
				.param("id", UUID.randomUUID()).param("d", doc).param("u", dentist).param("pos", position++).update();
		if (issue) {
			jdbc.sql("UPDATE patient_document SET status = 'PENDIENTE_FIRMA', issued_by = :u, issued_at = now(), unsigned_pdf_sha256 = :h WHERE id = :id")
					.param("u", dentist).param("h", HASH).param("id", doc).update();
		}
		return doc;
	}

	@Test
	void migratingFromV15KeepsHistoricalDocumentsUntouchedAndCreatesNoRetroactiveSnapshots() {
		seedHistory();
		professional("RP-UNICO-1", true);
		professional(null, true);
		assertThat(appliedVersion()).isEqualTo("15");
		assertThat(exists("app_user_professional_link")).isFalse();
		String before = fingerprintOfDocuments();

		migrateToLatest();

		assertThat(appliedVersion()).isEqualTo("16");
		assertThat(exists("app_user_professional_link")).isTrue();
		assertThat(exists("document_professional_snapshot")).isTrue();
		assertThat(fingerprintOfDocuments()).as("historical documents are byte-identical after V16").isEqualTo(before);
		assertThat(jdbc.sql("SELECT count(*) FROM document_professional_snapshot").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM app_user_professional_link").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT role_code FROM app_role_permission WHERE permission_code = 'professional:link'")
				.query(String.class).list()).containsExactly("ADMIN");

		// Historical documents that were issued but are still pending signature can be identified with this query.
		List<UUID> pending = jdbc.sql("""
				SELECT d.id FROM patient_document d, professional_link_cutover c
				 WHERE d.issued_at < c.applied_at
				   AND d.status IN ('PENDIENTE_FIRMA', 'ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO')
				   AND EXISTS (SELECT 1 FROM document_participant p WHERE p.document_id = d.id AND p.role IN ('DENTIST', 'ORTHODONTIST'))
				""").query(UUID.class).list();
		assertThat(pending).containsExactly(historicalPending);
		assertThat(pending).doesNotContain(historicalDraft);

		// A historical document keeps its historical signing rules; a document issued after V16 without snapshot does not.
		OffsetDateTime issuedAt = jdbc.sql("SELECT issued_at FROM patient_document WHERE id = :id").param("id", historicalPending)
				.query(OffsetDateTime.class).single();
		assertThatCode(() -> snapshots.requireValidForSigning(historicalPending, dentist, issuedAt)).doesNotThrowAnyException();
		UUID modern = document(true);
		OffsetDateTime modernIssuedAt = jdbc.sql("SELECT issued_at FROM patient_document WHERE id = :id").param("id", modern)
				.query(OffsetDateTime.class).single();
		assertThatThrownBy(() -> snapshots.requireValidForSigning(modern, dentist, modernIssuedAt)).isInstanceOf(ApiException.class)
				.hasMessageContaining("no tiene registrado su profesional responsable");
	}

	@Test
	void duplicateActiveRegistrationsMakeV16FailAtomicallyAndItAppliesOnceTheyAreResolved() {
		UUID first = professional("RP-DUP-1", true);
		UUID second = professional(" rp-dup-1 ", true); // same registration, different case and edge spaces
		String before = jdbc.sql("SELECT md5(string_agg(t::text, '|' ORDER BY id)) FROM clinic_professional t").query(String.class).single();

		assertThatThrownBy(this::migrateToLatest).isInstanceOf(FlywayException.class);

		assertThat(appliedVersion()).isEqualTo("15");
		assertThat(exists("app_user_professional_link")).as("nothing of V16 remains after the failure").isFalse();
		assertThat(exists("document_professional_snapshot")).isFalse();
		assertThat(jdbc.sql("SELECT count(*) FROM app_permission WHERE code = 'professional:link'").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT md5(string_agg(t::text, '|' ORDER BY id)) FROM clinic_professional t").query(String.class).single())
				.isEqualTo(before);

		jdbc.sql("UPDATE clinic_professional SET active = false WHERE id = :id").param("id", second).update();
		migrateToLatest();
		assertThat(appliedVersion()).isEqualTo("16");
		assertThat(jdbc.sql("SELECT count(*) FROM clinic_professional WHERE active").query(Long.class).single()).isEqualTo(1);
		assertThat(first).isNotNull();
	}

	@Test
	void aBlankRegistrationMakesV16FailAndRollBack() {
		jdbc.sql("INSERT INTO clinic_professional (id, full_name, license_number) VALUES (:id, 'Sin registro', '   ')")
				.param("id", UUID.randomUUID()).update();
		assertThatThrownBy(this::migrateToLatest).isInstanceOf(FlywayException.class);
		assertThat(appliedVersion()).isEqualTo("15");
		assertThat(exists("app_user_professional_link")).isFalse();
	}
}
