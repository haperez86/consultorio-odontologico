package com.sonrisa.documents.fidelity;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL access to {@code document_template_fidelity} (V18). The database enforces immutability and consistency. */
@Repository
public class TemplateFidelityRepository {

	/** One row of the assets of a template version. */
	public record Row(UUID templateVersionId, String originalSha256, String fieldmapJson, String fieldmapSha256, UUID basePdfFileId,
			String basePdfSha256, long basePdfSize, String converter, UUID createdBy, String createdByName, OffsetDateTime createdAt) {
	}

	/** The version row that the assets hang from, read with a lock when attaching. */
	public record VersionLock(UUID id, UUID templateId, String templateCode, int versionNo, String status, boolean approved,
			UUID originalFileId, String originalSha256) {
	}

	private final JdbcClient jdbc;

	TemplateFidelityRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Optional<Row> find(UUID versionId) {
		return jdbc.sql("""
				SELECT f.template_version_id, f.original_sha256, f.fieldmap::text AS fieldmap, f.fieldmap_sha256, f.base_pdf_file_id,
				       f.base_pdf_sha256, f.base_pdf_size, f.converter, f.created_by, u.display_name, f.created_at
				  FROM document_template_fidelity f JOIN app_user u ON u.id = f.created_by
				 WHERE f.template_version_id = :v
				""").param("v", versionId).query((rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
				rs.getString(4), rs.getObject(5, UUID.class), rs.getString(6), rs.getLong(7), rs.getString(8), rs.getObject(9, UUID.class),
				rs.getString(10), rs.getObject(11, OffsetDateTime.class))).optional();
	}

	Optional<VersionLock> lockVersion(UUID templateId, UUID versionId) {
		return jdbc.sql("""
				SELECT v.id, v.template_id, t.code, v.version_no, v.status, v.approved_at IS NOT NULL AS approved, v.original_file_id,
				       v.original_sha256
				  FROM document_template_version v JOIN document_template t ON t.id = v.template_id
				 WHERE v.id = :v AND v.template_id = :t FOR UPDATE OF v
				""").param("v", versionId).param("t", templateId).query((rs, n) -> new VersionLock(rs.getObject(1, UUID.class),
				rs.getObject(2, UUID.class), rs.getString(3), rs.getInt(4), rs.getString(5), rs.getBoolean(6), rs.getObject(7, UUID.class),
				rs.getString(8))).optional();
	}

	Optional<VersionLock> version(UUID versionId) {
		return jdbc.sql("""
				SELECT v.id, v.template_id, t.code, v.version_no, v.status, v.approved_at IS NOT NULL AS approved, v.original_file_id,
				       v.original_sha256
				  FROM document_template_version v JOIN document_template t ON t.id = v.template_id WHERE v.id = :v
				""").param("v", versionId).query((rs, n) -> new VersionLock(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
				rs.getString(3), rs.getInt(4), rs.getString(5), rs.getBoolean(6), rs.getObject(7, UUID.class), rs.getString(8))).optional();
	}

	void delete(UUID versionId) {
		jdbc.sql("DELETE FROM document_template_fidelity WHERE template_version_id = :v").param("v", versionId).update();
	}

	void insert(UUID versionId, String originalSha, String fieldmapJson, String fieldmapSha, UUID basePdfFileId, String basePdfSha,
			long basePdfSize, String converter, UUID by) {
		jdbc.sql("""
				INSERT INTO document_template_fidelity (template_version_id, original_sha256, fieldmap, fieldmap_sha256, base_pdf_file_id,
				       base_pdf_sha256, base_pdf_size, converter, created_by)
				VALUES (:v, :o, CAST(:m AS jsonb), :ms, :f, :bs, :sz, :c, :u)
				""").param("v", versionId).param("o", originalSha).param("m", fieldmapJson).param("ms", fieldmapSha)
				.param("f", basePdfFileId).param("bs", basePdfSha).param("sz", basePdfSize).param("c", converter).param("u", by).update();
	}
}
