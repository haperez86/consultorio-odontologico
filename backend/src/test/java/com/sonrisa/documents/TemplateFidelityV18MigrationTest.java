package com.sonrisa.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * Upgrade from V17 to V18 on a schema that already holds approved template versions and issued documents: nothing historical
 * is touched or invented, the new guards work, and the documented manual rollback leaves V17 behind. Synthetic data only.
 */
@TestPropertySource(properties = { "spring.flyway.target=17", "sonrisa.test.real-professionals=true" })
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class TemplateFidelityV18MigrationTest extends AbstractIntegrationTest {

	private static final String HASH = "a".repeat(64);

	@Autowired
	private Flyway flyway;
	@Autowired
	private DataSource dataSource;

	private UUID version;
	private UUID document;

	private void migrate() {
		Flyway.configure().configuration(flyway.getConfiguration()).target(MigrationVersion.fromVersion("18")).load().migrate();
	}

	private String appliedVersion() {
		return jdbc.sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1").query(String.class).single();
	}

	private boolean exists(String relation) {
		return jdbc.sql("SELECT to_regclass(:r) IS NOT NULL").param("r", relation).query(Boolean.class).single();
	}

	private String fingerprint() {
		return jdbc.sql("SELECT coalesce(md5(string_agg(t::text, '|' ORDER BY id)), '') FROM (SELECT id, status, field_values, unsigned_pdf_sha256, final_pdf_sha256, issued_at FROM patient_document) t")
				.query(String.class).single();
	}

	private UUID storedFile(UUID user, String type, String hash, long size) {
		UUID file = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO stored_file (id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by)
				VALUES (:id, :k, 'sintetico.bin', :t, :s, :h, 'CONSENT_TEMPLATE', :u)""").param("id", file).param("k", UUID.randomUUID())
				.param("t", type).param("s", size).param("h", hash).param("u", user).update();
		return file;
	}

	private UUID seedHistory(UUID user) {
		UUID template = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, 'Plantilla sintetica', 'PROCEDURE_CONSENT', :u)")
				.param("id", template).param("c", "HIS_" + template.toString().substring(0, 8).toUpperCase()).param("u", user).update();
		UUID file = storedFile(user, "application/octet-stream", HASH, 10);
		version = UUID.randomUUID();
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
				.param("id", patient).param("n", "H" + patient.toString().substring(0, 8)).param("u", user).update();
		document = UUID.randomUUID();
		jdbc.sql("INSERT INTO patient_document (id, patient_id, template_version_id, created_by, field_values) VALUES (:id, :p, :v, :u, '{\"a\":1}'::jsonb)")
				.param("id", document).param("p", patient).param("v", version).param("u", user).update();
		jdbc.sql("UPDATE patient_document SET status = 'PENDIENTE_FIRMA', issued_by = :u, issued_at = now(), unsigned_pdf_sha256 = :h WHERE id = :id")
				.param("u", user).param("h", HASH).param("id", document).update();
		return file;
	}

	@Test
	void upgradingFromV17LeavesHistoricalVersionsAndDocumentsUntouchedAndInventsNothing() {
		UUID user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		seedHistory(user);
		assertThat(appliedVersion()).isEqualTo("17");
		assertThat(exists("document_template_fidelity")).isFalse();
		String before = fingerprint();

		migrate();

		assertThat(appliedVersion()).isEqualTo("18");
		assertThat(exists("document_template_fidelity")).isTrue();
		assertThat(fingerprint()).as("historical documents are byte-identical after V18").isEqualTo(before);
		assertThat(jdbc.sql("SELECT count(*) FROM document_template_fidelity").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT fieldmap_sha256 IS NULL AND base_pdf_sha256 IS NULL FROM patient_document WHERE id = :id").param("id", document)
				.query(Boolean.class).single()).as("no backfill: old documents carry no invented assets").isTrue();
		assertThat(jdbc.sql("SELECT status FROM document_template_version WHERE id = :id").param("id", version).query(String.class).single())
				.isEqualTo("CURRENT");
	}

	@Test
	void anApprovedHistoricalVersionCanNeverReceiveAssetsAndEveryGuardOfTheTableWorks() {
		UUID user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		UUID docx = seedHistory(user);
		migrate();
		UUID pdf = storedFile(user, "application/pdf", "b".repeat(64), 20);
		String insert = """
				INSERT INTO document_template_fidelity (template_version_id, original_sha256, fieldmap, fieldmap_sha256, base_pdf_file_id,
				       base_pdf_sha256, base_pdf_size, converter, created_by)
				VALUES (:v, :o, '{}'::jsonb, :m, :f, :b, 20, 'test', :u)""";
		assertThatThrownBy(() -> jdbc.sql(insert).param("v", version).param("o", HASH).param("m", "c".repeat(64)).param("f", pdf)
				.param("b", "b".repeat(64)).param("u", user).update()).hasMessageContaining("never approved");

		// a draft accepts consistent assets and refuses a different DOCX hash, a non-PDF file and a wrong hash or size
		UUID draftVersion = UUID.randomUUID();
		UUID template = jdbc.sql("SELECT template_id FROM document_template_version WHERE id = :v").param("v", version).query(UUID.class).single();
		jdbc.sql("""
				INSERT INTO document_template_version (id, template_id, version_no, original_file_id, original_sha256, content, content_sha256, uploaded_by)
				VALUES (:id, :t, 2, :f, :h, '{"blocks":[]}'::jsonb, :h, :u)""").param("id", draftVersion).param("t", template).param("f", docx)
				.param("h", HASH).param("u", user).update();
		assertThatThrownBy(() -> jdbc.sql(insert).param("v", draftVersion).param("o", "d".repeat(64)).param("m", "c".repeat(64)).param("f", pdf)
				.param("b", "b".repeat(64)).param("u", user).update()).hasMessageContaining("same version");
		assertThatThrownBy(() -> jdbc.sql(insert).param("v", draftVersion).param("o", HASH).param("m", "c".repeat(64)).param("f", pdf)
				.param("b", "e".repeat(64)).param("u", user).update()).hasMessageContaining("does not match");
		assertThatThrownBy(() -> jdbc.sql(insert).param("v", draftVersion).param("o", HASH).param("m", "c".repeat(64)).param("f", docx)
				.param("b", HASH).param("u", user).update()).hasMessageContaining("does not match");
		assertThat(jdbc.sql(insert).param("v", draftVersion).param("o", HASH).param("m", "c".repeat(64)).param("f", pdf)
				.param("b", "b".repeat(64)).param("u", user).update()).isEqualTo(1);
		// the row exists, so the version cannot be deleted from under it
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM document_template_version WHERE id = :v").param("v", draftVersion).update()).isInstanceOf(Exception.class);
	}

	@Test
	void theApplicationRoleHasNoMoreThanTheTablePrivilegesItNeeds() {
		migrate();
		List<String> privileges = jdbc.sql("""
				SELECT privilege_type FROM information_schema.role_table_grants
				 WHERE table_schema = current_schema() AND table_name = 'document_template_fidelity' AND grantee <> current_user
				 ORDER BY privilege_type""").query(String.class).list();
		assertThat(privileges).doesNotContain("TRUNCATE", "REFERENCES", "TRIGGER");
	}

	@Test
	void theDocumentedManualRollbackLeavesTheSchemaAsV17() throws Exception {
		UUID user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		seedHistory(user);
		migrate();
		List<String> statements = new ArrayList<>();
		boolean inBlock = false;
		for (String line : Files.readAllLines(Path.of("src/main/resources/db/migration/V18__template_fidelity_assets.sql"))) {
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
		assertThat(exists("document_template_fidelity")).isFalse();
		assertThat(jdbc.sql("SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = 'patient_document' AND column_name IN ('fieldmap_sha256','base_pdf_sha256')")
				.query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace WHERE n.nspname = current_schema() AND (p.proname LIKE 'document_template_fidelity%' OR p.proname = 'patient_document_assets_guard')")
				.query(Long.class).single()).isZero();
		assertThat(appliedVersion()).isEqualTo("17");
		// re-applying works again and the historical document is still there
		migrate();
		assertThat(appliedVersion()).isEqualTo("18");
		assertThat(jdbc.sql("SELECT count(*) FROM patient_document WHERE id = :id").param("id", document).query(Long.class).single()).isEqualTo(1);
	}
}
