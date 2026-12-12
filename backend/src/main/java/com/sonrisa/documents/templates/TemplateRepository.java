package com.sonrisa.documents.templates;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL access to the template tables (V13). The database enforces immutability; this class only reads and writes. */
@Repository
class TemplateRepository {

	record TemplateRow(UUID id, String code, String name, String docClass, boolean active, OffsetDateTime createdAt) {
	}

	record VersionRow(UUID id, UUID templateId, int versionNo, String status, UUID originalFileId, String originalSha256,
			String contentSha256, UUID uploadedBy, OffsetDateTime uploadedAt, UUID approvedBy, OffsetDateTime approvedAt,
			String approvedByName, java.time.LocalDate validFrom, java.time.LocalDate validUntil) {
	}

	record FieldRow(UUID id, String key, String label, String type, boolean required, String source, String optionsJson,
			String anchor, int position) {
	}

	record RoleRow(String role, boolean required, int position) {
	}

	record CatalogRow(UUID id, String code, String name, String docClass, boolean active, UUID currentVersionId,
			Integer currentVersionNo, OffsetDateTime approvedAt, UUID latestVersionId, Integer latestVersionNo,
			String latestStatus) {
	}

	private static final String VERSION_COLUMNS = """
			id, template_id, version_no, status, original_file_id, original_sha256, content_sha256, uploaded_by,
			uploaded_at, approved_by, approved_at,
			(SELECT u.display_name FROM app_user u WHERE u.id = approved_by) AS approved_by_name, valid_from, valid_until""";

	private final JdbcClient jdbc;

	TemplateRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	List<CatalogRow> catalog() {
		return jdbc.sql("""
				SELECT t.id, t.code, t.name, t.doc_class, t.active,
				       cv.id AS current_id, cv.version_no AS current_no, cv.approved_at,
				       lv.id AS latest_id, lv.version_no AS latest_no, lv.status AS latest_status
				  FROM document_template t
				  LEFT JOIN document_template_version cv ON cv.template_id = t.id AND cv.status = 'CURRENT'
				  LEFT JOIN LATERAL (SELECT v.id, v.version_no, v.status FROM document_template_version v
				                      WHERE v.template_id = t.id ORDER BY v.version_no DESC LIMIT 1) lv ON true
				 ORDER BY lower(t.name), t.id
				""").query((rs, n) -> new CatalogRow(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
				rs.getString("doc_class"), rs.getBoolean("active"), rs.getObject("current_id", UUID.class),
				(Integer) rs.getObject("current_no"), rs.getObject("approved_at", OffsetDateTime.class),
				rs.getObject("latest_id", UUID.class), (Integer) rs.getObject("latest_no"), rs.getString("latest_status")))
				.list();
	}

	Optional<TemplateRow> findTemplate(UUID id) {
		return jdbc.sql("SELECT id, code, name, doc_class, active, created_at FROM document_template WHERE id = :id")
				.param("id", id).query(this::template).optional();
	}

	boolean codeExists(String code) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM document_template WHERE code = :c)").param("c", code)
				.query(Boolean.class).single();
	}

	void insertTemplate(UUID id, String code, String name, String docClass, UUID createdBy) {
		jdbc.sql("INSERT INTO document_template (id, code, name, doc_class, created_by) VALUES (:id, :c, :n, :d, :u)")
				.param("id", id).param("c", code).param("n", name).param("d", docClass).param("u", createdBy).update();
	}

	int nextVersionNo(UUID templateId) {
		return jdbc.sql("SELECT coalesce(max(version_no), 0) + 1 FROM document_template_version WHERE template_id = :t")
				.param("t", templateId).query(Integer.class).single();
	}

	/** The content hash is computed by PostgreSQL over the normalized jsonb text, so it can be re-verified later. */
	void insertVersion(UUID id, UUID templateId, int versionNo, UUID originalFileId, String originalSha256,
			String contentJson, UUID uploadedBy) {
		jdbc.sql("""
				INSERT INTO document_template_version (id, template_id, version_no, original_file_id, original_sha256,
				                                       content, content_sha256, uploaded_by)
				VALUES (:id, :t, :n, :f, :h, CAST(:c AS jsonb),
				        encode(sha256(convert_to(CAST(:c AS jsonb)::text, 'UTF8')), 'hex'), :u)
				""").param("id", id).param("t", templateId).param("n", versionNo).param("f", originalFileId)
				.param("h", originalSha256).param("c", contentJson).param("u", uploadedBy).update();
	}

	Optional<VersionRow> findVersion(UUID id) {
		return jdbc.sql("SELECT " + VERSION_COLUMNS + " FROM document_template_version WHERE id = :id").param("id", id)
				.query(this::version).optional();
	}

	List<VersionRow> versions(UUID templateId) {
		return jdbc.sql("SELECT " + VERSION_COLUMNS + " FROM document_template_version WHERE template_id = :t ORDER BY version_no DESC")
				.param("t", templateId).query(this::version).list();
	}

	Optional<VersionRow> currentVersion(UUID templateId) {
		return jdbc.sql("SELECT " + VERSION_COLUMNS + " FROM document_template_version WHERE template_id = :t AND status = 'CURRENT'")
				.param("t", templateId).query(this::version).optional();
	}

	String contentJson(UUID versionId) {
		return jdbc.sql("SELECT content::text FROM document_template_version WHERE id = :id").param("id", versionId)
				.query(String.class).single();
	}

	/** Recomputes the SHA-256 of the stored content; equals {@code content_sha256} unless the row was tampered with. */
	boolean contentHashMatches(UUID versionId) {
		return jdbc.sql("""
				SELECT content_sha256 = encode(sha256(convert_to(content::text, 'UTF8')), 'hex')
				  FROM document_template_version WHERE id = :id
				""").param("id", versionId).query(Boolean.class).single();
	}

	void setStatus(UUID versionId, String status) {
		jdbc.sql("UPDATE document_template_version SET status = :s WHERE id = :id").param("s", status).param("id", versionId).update();
	}

	void approve(UUID versionId, UUID approvedBy, java.time.LocalDate validFrom, java.time.LocalDate validUntil) {
		jdbc.sql("""
				UPDATE document_template_version SET status = 'CURRENT', approved_by = :u, approved_at = now(),
				       valid_from = :from, valid_until = :until WHERE id = :id
				""").param("u", approvedBy).param("from", validFrom, java.sql.Types.DATE).param("until", validUntil, java.sql.Types.DATE)
				.param("id", versionId).update();
	}

	void setTemplateActive(UUID templateId, boolean active) {
		jdbc.sql("UPDATE document_template SET active = :a WHERE id = :id").param("a", active).param("id", templateId).update();
	}

	List<FieldRow> fields(UUID versionId) {
		return jdbc.sql("""
				SELECT id, field_key, label, field_type, required, source, options::text AS options, anchor, position
				  FROM document_template_field WHERE version_id = :v ORDER BY position, field_key
				""").param("v", versionId).query((rs, n) -> new FieldRow(rs.getObject("id", UUID.class), rs.getString("field_key"),
				rs.getString("label"), rs.getString("field_type"), rs.getBoolean("required"), rs.getString("source"),
				rs.getString("options"), rs.getString("anchor"), rs.getInt("position"))).list();
	}

	void deleteFields(UUID versionId) {
		jdbc.sql("DELETE FROM document_template_field WHERE version_id = :v").param("v", versionId).update();
	}

	void insertField(UUID versionId, String key, String label, String type, boolean required, String source,
			String optionsJson, String anchor, int position) {
		jdbc.sql("""
				INSERT INTO document_template_field (id, version_id, field_key, label, field_type, required, source, options, anchor, position)
				VALUES (:id, :v, :k, :l, :t, :r, :s, CAST(:o AS jsonb), :a, :p)
				""").param("id", UUID.randomUUID()).param("v", versionId).param("k", key).param("l", label).param("t", type)
				.param("r", required).param("s", source).param("o", optionsJson).param("a", anchor).param("p", position).update();
	}

	List<RoleRow> roles(UUID versionId) {
		return jdbc.sql("SELECT role, required, position FROM document_template_role WHERE version_id = :v ORDER BY position, role")
				.param("v", versionId).query((rs, n) -> new RoleRow(rs.getString("role"), rs.getBoolean("required"), rs.getInt("position")))
				.list();
	}

	void deleteRoles(UUID versionId) {
		jdbc.sql("DELETE FROM document_template_role WHERE version_id = :v").param("v", versionId).update();
	}

	void insertRole(UUID versionId, String role, boolean required, int position) {
		jdbc.sql("INSERT INTO document_template_role (id, version_id, role, required, position) VALUES (:id, :v, :r, :q, :p)")
				.param("id", UUID.randomUUID()).param("v", versionId).param("r", role).param("q", required).param("p", position).update();
	}

	private TemplateRow template(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new TemplateRow(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
				rs.getString("doc_class"), rs.getBoolean("active"), rs.getObject("created_at", OffsetDateTime.class));
	}

	private VersionRow version(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new VersionRow(rs.getObject("id", UUID.class), rs.getObject("template_id", UUID.class), rs.getInt("version_no"),
				rs.getString("status"), rs.getObject("original_file_id", UUID.class), rs.getString("original_sha256"),
				rs.getString("content_sha256"), rs.getObject("uploaded_by", UUID.class),
				rs.getObject("uploaded_at", OffsetDateTime.class), rs.getObject("approved_by", UUID.class),
				rs.getObject("approved_at", OffsetDateTime.class), rs.getString("approved_by_name"),
				rs.getObject("valid_from", java.time.LocalDate.class), rs.getObject("valid_until", java.time.LocalDate.class));
	}
}
