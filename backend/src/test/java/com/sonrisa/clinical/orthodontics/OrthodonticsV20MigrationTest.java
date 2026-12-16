package com.sonrisa.clinical.orthodontics;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.sonrisa.support.AbstractIntegrationTest;

/**
 * Upgrade from V19 to V20 on a schema that already holds issued documents and clinical data: nothing historical is touched or
 * invented, the new structures start empty, and the documented manual rollback leaves the schema at V19. Synthetic data only.
 * (A clean installation from V1 is what every other integration test does.)
 */
@TestPropertySource(properties = { "spring.flyway.target=19", "sonrisa.test.real-professionals=true" })
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class OrthodonticsV20MigrationTest extends AbstractIntegrationTest {

	private static final String HASH = "a".repeat(64);
	/** The document and clinical tables of V12 to V19 whose rows must be byte-identical after V20. */
	private static final List<String> HISTORICAL = List.of("patient_document", "document_participant", "document_event", "signing_link",
			"signature_evidence", "authorization_decision", "session_control_entry", "document_filled_copy", "document_template_version",
			"document_template", "document_template_fidelity", "clinical_record", "clinical_encounter", "clinical_diagnosis", "treatment_plan",
			"treatment_item", "patient", "stored_file");

	@Autowired
	private Flyway flyway;
	@Autowired
	private DataSource dataSource;

	private UUID document;

	private void migrate() {
		Flyway.configure().configuration(flyway.getConfiguration()).target(MigrationVersion.fromVersion("20")).load().migrate();
	}

	private String appliedVersion() {
		return jdbc.sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1").query(String.class).single();
	}

	private boolean exists(String relation) {
		return jdbc.sql("SELECT to_regclass(:r) IS NOT NULL").param("r", relation).query(Boolean.class).single();
	}

	private String md5(String table) {
		return jdbc.sql("SELECT coalesce(md5(string_agg(t::text, '|' ORDER BY t::text)), '') FROM " + table + " t").query(String.class).single();
	}

	private List<String> fingerprints() {
		return HISTORICAL.stream().map(t -> t + "=" + md5(t)).toList();
	}

	private void seedHistory() {
		UUID user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		UUID template = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, 'Plantilla sintetica', 'PROCEDURE_CONSENT', :u)")
				.param("id", template).param("c", "HIS_" + template.toString().substring(0, 8).toUpperCase()).param("u", user).update();
		UUID file = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO stored_file (id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by)
				VALUES (:id, :k, 'sintetico.bin', 'application/octet-stream', 10, :h, 'CONSENT_TEMPLATE', :u)""").param("id", file)
				.param("k", UUID.randomUUID()).param("h", HASH).param("u", user).update();
		UUID version = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO document_template_version (id, template_id, version_no, original_file_id, original_sha256, content, content_sha256, uploaded_by)
				VALUES (:id, :t, 1, :f, :h, '{"blocks":[]}'::jsonb, :h, :u)""").param("id", version).param("t", template).param("f", file)
				.param("h", HASH).param("u", user).update();
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", version).update();
		jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
				.param("u", user).param("id", version).update();
		UUID patient = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name, name_key,
				                     search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01', '3000000000', :u)""")
				.param("id", patient).param("n", "M" + patient.toString().substring(0, 8)).param("u", user).update();
		UUID record = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", record).param("p", patient).param("u", user).update();
		document = UUID.randomUUID();
		jdbc.sql("INSERT INTO patient_document (id, patient_id, record_id, template_version_id, created_by, field_values) VALUES (:id, :p, :r, :v, :u, '{\"a\":1}'::jsonb)")
				.param("id", document).param("p", patient).param("r", record).param("v", version).param("u", user).update();
		jdbc.sql("UPDATE patient_document SET status = 'PENDIENTE_FIRMA', issued_by = :u, issued_at = now(), unsigned_pdf_sha256 = :h WHERE id = :id")
				.param("u", user).param("h", HASH).param("id", document).update();
	}

	@Test
	void upgradingFromV19LeavesEveryHistoricalTableByteIdenticalAndTheNewStructuresEmpty() {
		seedHistory();
		assertThat(appliedVersion()).isEqualTo("19");
		assertThat(exists("clinical_value_version")).isFalse();
		List<String> before = fingerprints();

		migrate();

		assertThat(appliedVersion()).isEqualTo("20");
		assertThat(fingerprints()).as("patient_document and the tables of V12-V19 are byte-identical").isEqualTo(before);
		for (String table : List.of("clinical_value_version", "clinical_value_confirmation", "document_clinical_snapshot", "clinical_value_current")) {
			assertThat(exists(table)).as(table).isTrue();
			assertThat(jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single()).as("no backfill of " + table).isZero();
		}
		assertThat(jdbc.sql("SELECT count(*) FROM patient_document WHERE id = :id").param("id", document).query(Long.class).single()).isEqualTo(1);
		// the pre-V20 document has no snapshot and none can be added to it now that it is issued
		assertThat(jdbc.sql("SELECT count(*) FROM document_clinical_snapshot WHERE document_id = :d").param("d", document).query(Long.class).single()).isZero();
		List<String> privileges = jdbc.sql("""
				SELECT privilege_type FROM information_schema.role_table_grants
				 WHERE table_schema = current_schema() AND table_name IN ('clinical_value_version', 'clinical_value_confirmation', 'document_clinical_snapshot')
				   AND grantee <> current_user ORDER BY privilege_type""").query(String.class).list();
		assertThat(privileges).doesNotContain("UPDATE", "DELETE", "TRUNCATE");
	}

	@Test
	void theDocumentedManualRollbackLeavesTheSchemaAsV19AndV20CanBeAppliedAgain() throws Exception {
		seedHistory();
		List<String> before = fingerprints();
		migrate();
		List<String> statements = new ArrayList<>();
		boolean inBlock = false;
		for (String line : Files.readAllLines(Path.of("src/main/resources/db/migration/V20__orthodontic_clinical_values.sql"))) {
			if (line.startsWith("-- ROLLBACK")) {
				inBlock = true;
				continue;
			}
			if (inBlock && line.startsWith("--   ")) {
				statements.add(line.substring(5));
			}
		}
		assertThat(statements).isNotEmpty();
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			for (String sql : statements) {
				statement.execute(sql);
			}
		}
		assertThat(exists("clinical_value_version")).isFalse();
		assertThat(exists("clinical_value_current")).isFalse();
		assertThat(exists("document_clinical_snapshot")).isFalse();
		assertThat(appliedVersion()).isEqualTo("19");
		assertThat(fingerprints()).isEqualTo(before);
		migrate();
		assertThat(appliedVersion()).isEqualTo("20");
		assertThat(exists("clinical_value_version")).isTrue();
	}
}
