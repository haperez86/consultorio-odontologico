package com.sonrisa.clinical.orthodontics.persistence;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL access to the orthodontic values (V20). Insert-only: the database refuses any change of what is stored. */
@Repository
public class ClinicalValueRepository {

	/** One version with the confirmation it has, if any. */
	public record VersionRow(UUID id, UUID recordId, String fieldKey, int versionNo, String valueKind, String valueText,
			List<Integer> teeth, String scopeCode, String justification, String printedJustification, String source, String action,
			UUID enteredBy, String enteredByName, OffsetDateTime enteredAt, UUID confirmationId, UUID confirmedBy,
			String confirmedByName, OffsetDateTime confirmedAt, String confirmedContentSha256) {

		public boolean confirmed() {
			return confirmationId != null;
		}
	}

	/** A frozen value of a document. */
	public record SnapshotRow(UUID id, UUID documentId, String fieldKey, String valueKind, String valueText, List<Integer> teeth,
			String scopeCode, String justification, String printedJustification, String source, UUID confirmedBy,
			String confirmedByName, OffsetDateTime confirmedAt, UUID confirmationId, UUID sourceVersionId,
			String confirmedContentSha256, String snapshotSha256, OffsetDateTime createdAt, int versionNo) {
	}

	/** A treatment item with a tooth, as the origin of a suggestion. */
	public record PlanTooth(UUID itemId, int seq, int toothCode, String planTitle) {
	}

	private static final String VERSION_SELECT = """
			SELECT v.id, v.record_id, v.field_key, v.version_no, v.value_kind, v.value_text, v.teeth, v.scope_code,
			       v.justification, v.printed_justification, v.source, v.action, v.entered_by, eu.display_name AS entered_name,
			       v.entered_at, c.id AS confirmation_id, c.confirmed_by, cu.display_name AS confirmed_name, c.confirmed_at,
			       c.confirmed_content_sha256
			FROM clinical_value_version v
			JOIN app_user eu ON eu.id = v.entered_by
			LEFT JOIN clinical_value_confirmation c ON c.version_id = v.id
			LEFT JOIN app_user cu ON cu.id = c.confirmed_by
			""";

	private final JdbcClient jdbc;

	ClinicalValueRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	static List<Integer> teeth(ResultSet rs, String column) throws SQLException {
		Array array = rs.getArray(column);
		if (array == null) {
			return null;
		}
		Object[] values = (Object[]) array.getArray();
		return Arrays.stream(values).map(v -> ((Number) v).intValue()).toList();
	}

	private static String teethLiteral(List<Integer> teeth) {
		return teeth == null ? null : teeth.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
	}

	private VersionRow map(ResultSet rs, int n) throws SQLException {
		return new VersionRow(rs.getObject("id", UUID.class), rs.getObject("record_id", UUID.class), rs.getString("field_key"),
				rs.getInt("version_no"), rs.getString("value_kind"), rs.getString("value_text"), teeth(rs, "teeth"),
				rs.getString("scope_code"), rs.getString("justification"), rs.getString("printed_justification"),
				rs.getString("source"), rs.getString("action"), rs.getObject("entered_by", UUID.class), rs.getString("entered_name"),
				rs.getObject("entered_at", OffsetDateTime.class), rs.getObject("confirmation_id", UUID.class),
				rs.getObject("confirmed_by", UUID.class), rs.getString("confirmed_name"),
				rs.getObject("confirmed_at", OffsetDateTime.class), rs.getString("confirmed_content_sha256"));
	}

	/** The latest version of every field of the record (the value in force), confirmed or not. */
	public List<VersionRow> current(UUID recordId) {
		return jdbc.sql(VERSION_SELECT + """
				 WHERE v.record_id = :r AND NOT EXISTS (SELECT 1 FROM clinical_value_version n WHERE n.record_id = v.record_id
				       AND n.field_key = v.field_key AND n.version_no > v.version_no)
				 ORDER BY v.field_key""").param("r", recordId).query(this::map).list();
	}

	public Optional<VersionRow> latest(UUID recordId, String fieldKey) {
		return jdbc.sql(VERSION_SELECT + " WHERE v.record_id = :r AND v.field_key = :k ORDER BY v.version_no DESC LIMIT 1")
				.param("r", recordId).param("k", fieldKey).query(this::map).optional();
	}

	public List<VersionRow> history(UUID recordId, String fieldKey) {
		return jdbc.sql(VERSION_SELECT + " WHERE v.record_id = :r AND v.field_key = :k ORDER BY v.version_no DESC")
				.param("r", recordId).param("k", fieldKey).query(this::map).list();
	}

	public Optional<VersionRow> version(UUID versionId) {
		return jdbc.sql(VERSION_SELECT + " WHERE v.id = :id").param("id", versionId).query(this::map).optional();
	}

	/** Inserts the next version; a concurrent insert of the same number fails on the unique constraint (409 upstream). */
	public void insertVersion(UUID id, UUID recordId, String fieldKey, int versionNo, String kind, String valueText,
			List<Integer> teeth, String scopeCode, String justification, String printed, String source, String refType, UUID refId,
			String action, UUID supersedesId, UUID enteredBy) {
		jdbc.sql("""
				INSERT INTO clinical_value_version (id, record_id, field_key, version_no, value_kind, value_text, teeth, scope_code,
				       justification, printed_justification, source, source_ref_type, source_ref_id, action, supersedes_id, entered_by)
				VALUES (:id, :r, :k, :n, :kind, :text, CAST(:teeth AS smallint[]), :scope, :j, :p, :source, :refType, :refId,
				        :action, :sup, :by)""")
				.param("id", id).param("r", recordId).param("k", fieldKey).param("n", versionNo).param("kind", kind)
				.param("text", valueText, Types.VARCHAR).param("teeth", teethLiteral(teeth), Types.VARCHAR)
				.param("scope", scopeCode, Types.VARCHAR).param("j", justification, Types.VARCHAR)
				.param("p", printed, Types.VARCHAR).param("source", source).param("refType", refType, Types.VARCHAR)
				.param("refId", refId, Types.OTHER).param("action", action).param("sup", supersedesId, Types.OTHER)
				.param("by", enteredBy).update();
	}

	/** The confirmation time is the database's clock; the client never provides it. */
	public void insertConfirmation(UUID id, VersionRow version, UUID confirmedBy, String contentSha256) {
		jdbc.sql("""
				INSERT INTO clinical_value_confirmation (id, version_id, record_id, field_key, version_no, confirmed_by,
				       confirmed_content_sha256)
				VALUES (:id, :v, :r, :k, :n, :by, :sha)""")
				.param("id", id).param("v", version.id()).param("r", version.recordId()).param("k", version.fieldKey())
				.param("n", version.versionNo()).param("by", confirmedBy).param("sha", contentSha256).update();
	}

	/** Treatment items of the record that name a tooth and are not cancelled: the only source of a tooth suggestion. */
	public List<PlanTooth> planTeeth(UUID recordId) {
		return jdbc.sql("""
				SELECT i.id, i.seq, i.tooth_code, p.title
				FROM treatment_item i JOIN treatment_plan p ON p.id = i.plan_id AND p.record_id = i.record_id
				WHERE i.record_id = :r AND i.tooth_code IS NOT NULL AND i.status <> 'CANCELADO' AND p.status <> 'CANCELADO'
				ORDER BY p.created_at, i.seq""").param("r", recordId)
				.query((rs, n) -> new PlanTooth(rs.getObject("id", UUID.class), rs.getInt("seq"), rs.getInt("tooth_code"),
						rs.getString("title")))
				.list();
	}

	public Optional<PlanTooth> planTooth(UUID recordId, UUID itemId) {
		return planTeeth(recordId).stream().filter(t -> t.itemId().equals(itemId)).findFirst();
	}

	/** Active diagnoses in force, only as a reference for the dentist (never copied). */
	public List<String> activeDiagnoses(UUID recordId) {
		return jdbc.sql("""
				SELECT d.description FROM clinical_diagnosis d
				WHERE d.record_id = :r AND d.status = 'ACTIVE'
				  AND NOT EXISTS (SELECT 1 FROM clinical_diagnosis s WHERE s.supersedes_id = d.id)
				ORDER BY d.created_at DESC""").param("r", recordId).query(String.class).list();
	}

	// ---- document snapshot -----------------------------------------------------------------------------------------

	private SnapshotRow mapSnapshot(ResultSet rs, int n) throws SQLException {
		return new SnapshotRow(rs.getObject("id", UUID.class), rs.getObject("document_id", UUID.class), rs.getString("field_key"),
				rs.getString("value_kind"), rs.getString("value_text"), teeth(rs, "teeth"), rs.getString("scope_code"),
				rs.getString("justification"), rs.getString("printed_justification"), rs.getString("source"),
				rs.getObject("confirmed_by", UUID.class), rs.getString("confirmed_name"),
				rs.getObject("confirmed_at", OffsetDateTime.class), rs.getObject("confirmation_id", UUID.class),
				rs.getObject("source_version_id", UUID.class), rs.getString("confirmed_content_sha256"),
				rs.getString("snapshot_sha256"), rs.getObject("created_at", OffsetDateTime.class), rs.getInt("version_no"));
	}

	public List<SnapshotRow> snapshot(UUID documentId) {
		return jdbc.sql("""
				SELECT s.id, s.document_id, s.field_key, s.value_kind, s.value_text, s.teeth, s.scope_code, s.justification,
				       s.printed_justification, s.source, s.confirmed_by, u.display_name AS confirmed_name, s.confirmed_at,
				       s.confirmation_id, s.source_version_id, s.confirmed_content_sha256, s.snapshot_sha256, s.created_at,
				       v.version_no
				FROM document_clinical_snapshot s JOIN app_user u ON u.id = s.confirmed_by
				JOIN clinical_value_version v ON v.id = s.source_version_id
				WHERE s.document_id = :d ORDER BY s.field_key""").param("d", documentId).query(this::mapSnapshot).list();
	}

	public void insertSnapshot(UUID id, UUID documentId, VersionRow v, String snapshotSha256) {
		jdbc.sql("""
				INSERT INTO document_clinical_snapshot (id, document_id, field_key, value_kind, value_text, teeth, scope_code,
				       justification, printed_justification, source, confirmed_by, confirmed_at, confirmation_id, source_version_id,
				       confirmed_content_sha256, snapshot_sha256)
				VALUES (:id, :d, :k, :kind, :text, CAST(:teeth AS smallint[]), :scope, :j, :p, :source, :by, :at, :c, :v, :csha, :ssha)""")
				.param("id", id).param("d", documentId).param("k", v.fieldKey()).param("kind", v.valueKind())
				.param("text", v.valueText(), Types.VARCHAR).param("teeth", teethLiteral(v.teeth()), Types.VARCHAR)
				.param("scope", v.scopeCode(), Types.VARCHAR).param("j", v.justification(), Types.VARCHAR)
				.param("p", v.printedJustification(), Types.VARCHAR).param("source", v.source()).param("by", v.confirmedBy())
				.param("at", v.confirmedAt()).param("c", v.confirmationId()).param("v", v.id())
				.param("csha", v.confirmedContentSha256()).param("ssha", snapshotSha256).update();
	}
}
