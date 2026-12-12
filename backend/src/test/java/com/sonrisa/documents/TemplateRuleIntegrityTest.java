package com.sonrisa.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sonrisa.support.AbstractIntegrationTest;

/** Database guarantees around templates, approval metadata and the service/template matrix. Synthetic data only. */
class TemplateRuleIntegrityTest extends AbstractIntegrationTest {

	private static final String HASH = "c".repeat(64);

	private UUID user;
	private UUID template;
	private UUID service;

	@BeforeEach
	void seed() {
		user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		service = jdbc.sql("SELECT id FROM service ORDER BY name_key LIMIT 1").query(UUID.class).single();
		template = UUID.randomUUID();
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, 'Sintetica', 'OTHER', :u)")
				.param("id", template).param("c", "INTEG_" + template.toString().substring(0, 8).toUpperCase())
				.param("u", user).update();
	}

	private UUID version(int number) {
		UUID file = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO stored_file (id, storage_key, original_name, content_type, size_bytes, sha256, category, uploaded_by)
				VALUES (:id, :k, 's.bin', 'application/octet-stream', 10, :h, 'CONSENT_TEMPLATE', :u)
				""").param("id", file).param("k", UUID.randomUUID()).param("h", HASH).param("u", user).update();
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO document_template_version (id, template_id, version_no, original_file_id, original_sha256, content,
				                                       content_sha256, uploaded_by)
				VALUES (:id, :t, :n, :f, :h, '{"blocks":[]}'::jsonb, :h, :u)
				""").param("id", id).param("t", template).param("n", number).param("f", file).param("h", HASH).param("u", user).update();
		return id;
	}

	private void approve(UUID version) {
		jdbc.sql("UPDATE document_template_version SET status = 'IN_REVIEW' WHERE id = :id").param("id", version).update();
		jdbc.sql("UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now() WHERE id = :id")
				.param("u", user).param("id", version).update();
	}

	@Test
	void approvalMetadataNeverChangesAndNeverApprovedVersionsCannotComeBack() {
		UUID approved = version(1);
		approve(approved);
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_version SET approved_at = now() - interval '1 day' WHERE id = :id")
				.param("id", approved).update()).hasMessageContaining("approval");
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_version SET approved_by = NULL WHERE id = :id")
				.param("id", approved).update()).hasMessageContaining("approval");

		UUID neverApproved = version(2);
		jdbc.sql("UPDATE document_template_version SET status = 'INACTIVE' WHERE id = :id").param("id", neverApproved).update();
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_version SET status = 'CURRENT' WHERE id = :id")
				.param("id", neverApproved).update()).hasMessageContaining("transition");

		// An approved version that was retired can return, but only when no other version is in force.
		jdbc.sql("UPDATE document_template_version SET status = 'INACTIVE' WHERE id = :id").param("id", approved).update();
		UUID second = version(3);
		approve(second);
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_version SET status = 'CURRENT' WHERE id = :id")
				.param("id", approved).update()).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
	}

	@Test
	void rulesAndTemplatesAreNeverDeletedAndTheMatrixHasNoDuplicates() {
		UUID rule = UUID.randomUUID();
		jdbc.sql("INSERT INTO procedure_document_rule (id, service_id, template_id, level, created_by) VALUES (:id, :s, :t, 'REQUIRED', :u)")
				.param("id", rule).param("s", service).param("t", template).param("u", user).update();
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM procedure_document_rule WHERE id = :id").param("id", rule).update())
				.hasMessageContaining("deactivated, not deleted");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM document_template WHERE id = :id").param("id", template).update())
				.hasMessageContaining("deactivated, not deleted");
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO procedure_document_rule (id, service_id, template_id, level, created_by) VALUES (:id, :s, :t, 'OPTIONAL', :u)")
				.param("id", UUID.randomUUID()).param("s", service).param("t", template).param("u", user).update())
				.isInstanceOf(org.springframework.dao.DuplicateKeyException.class);

		// "Any service" counts as one slot too: NULL must not slip past the uniqueness rule.
		String any = "INSERT INTO procedure_document_rule (id, service_id, template_id, level, created_by) VALUES (:id, NULL, :t, 'OPTIONAL', :u)";
		jdbc.sql(any).param("id", UUID.randomUUID()).param("t", template).param("u", user).update();
		assertThatThrownBy(() -> jdbc.sql(any).param("id", UUID.randomUUID()).param("t", template).param("u", user).update())
				.isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
		assertThat(jdbc.sql("SELECT count(*) FROM procedure_document_rule WHERE template_id = :t").param("t", template)
				.query(Long.class).single()).isEqualTo(2L);
	}
}
