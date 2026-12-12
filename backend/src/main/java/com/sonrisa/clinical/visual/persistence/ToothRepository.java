package com.sonrisa.clinical.visual.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.clinical.visual.domain.Author;
import com.sonrisa.clinical.visual.domain.DiagnosisEntry;
import com.sonrisa.clinical.visual.domain.ToothCondition;
import com.sonrisa.clinical.visual.domain.ToothFindingEntry;

/** SQL access to {@code tooth_condition}, {@code tooth_finding} and {@code clinical_diagnosis}. */
@Repository
public class ToothRepository {

	private static final String FINDING_SELECT = """
			SELECT f.id, f.tooth_code, f.surface, f.condition_code, c.name AS condition_name, f.notes,
			       f.encounter_id, f.supersedes_id, f.created_at, f.created_by, u.display_name AS author_name
			FROM tooth_finding f
			JOIN tooth_condition c ON c.code = f.condition_code
			JOIN app_user u ON u.id = f.created_by""";

	private static final String DIAGNOSIS_SELECT = """
			SELECT d.id, d.tooth_code, d.description, d.status, d.encounter_id, d.supersedes_id, d.created_at,
			       d.created_by, u.display_name AS author_name
			FROM clinical_diagnosis d JOIN app_user u ON u.id = d.created_by""";

	private final JdbcClient jdbc;

	ToothRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<ToothCondition> activeConditions() {
		return jdbc.sql("""
				SELECT code, name, applies_to, category, validated FROM tooth_condition
				WHERE active ORDER BY sort_order""").query(this::mapCondition).list();
	}

	public Optional<ToothCondition> activeCondition(String code) {
		return jdbc.sql("""
				SELECT code, name, applies_to, category, validated FROM tooth_condition
				WHERE code = :code AND active""").param("code", code).query(this::mapCondition).optional();
	}

	// ---- findings ----

	/** Findings of the record that nobody supersedes, for teeth below or from 50 (adult or temporary). */
	public List<ToothFindingEntry> currentFindings(UUID recordId, boolean temporary) {
		return jdbc.sql(FINDING_SELECT + " " + """
				 WHERE f.record_id = :recordId
				   AND NOT EXISTS (SELECT 1 FROM tooth_finding s WHERE s.supersedes_id = f.id)
				   AND (f.tooth_code >= 50) = :temporary
				 ORDER BY f.tooth_code, f.created_at""")
				.param("recordId", recordId).param("temporary", temporary).query(this::mapFinding).list();
	}

	public List<ToothFindingEntry> findingHistory(UUID recordId, int toothCode) {
		return jdbc.sql(FINDING_SELECT + " " + """
				 WHERE f.record_id = :recordId AND f.tooth_code = :tooth ORDER BY f.created_at, f.id""")
				.param("recordId", recordId).param("tooth", toothCode).query(this::mapFinding).list();
	}

	/** Serializes concurrent writers of the same tooth + surface for the rest of the transaction. */
	public void lockSlot(UUID recordId, int toothCode, String surface) {
		jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))")
				.param("key", "tooth_finding:" + recordId + ":" + toothCode + ":" + (surface == null ? "-" : surface))
				.query((rs, n) -> 1).list();
	}

	public Optional<UUID> currentFindingId(UUID recordId, int toothCode, String surface) {
		String surfaceFilter = surface == null ? "f.surface IS NULL" : "f.surface = :surface";
		var spec = jdbc.sql("SELECT f.id FROM tooth_finding f WHERE f.record_id = :recordId AND f.tooth_code = :tooth AND "
				+ surfaceFilter + " AND NOT EXISTS (SELECT 1 FROM tooth_finding s WHERE s.supersedes_id = f.id)")
				.param("recordId", recordId).param("tooth", toothCode);
		if (surface != null) {
			spec = spec.param("surface", surface);
		}
		return spec.query(UUID.class).optional();
	}

	public void insertFinding(UUID id, UUID recordId, UUID encounterId, int toothCode, String surface,
			String conditionCode, String notes, UUID supersedesId, UUID createdBy) {
		jdbc.sql("""
				INSERT INTO tooth_finding (id, record_id, encounter_id, tooth_code, surface, condition_code, notes,
				       supersedes_id, created_by)
				VALUES (:id, :recordId, :encounterId, :tooth, :surface, :condition, :notes, :supersedes, :createdBy)""")
				.param("id", id).param("recordId", recordId).param("encounterId", encounterId)
				.param("tooth", toothCode).param("surface", surface, Types.VARCHAR)
				.param("condition", conditionCode).param("notes", notes, Types.VARCHAR)
				.param("supersedes", supersedesId, Types.OTHER).param("createdBy", createdBy).update();
	}

	public ToothFindingEntry finding(UUID id) {
		return jdbc.sql(FINDING_SELECT + " WHERE f.id = :id").param("id", id).query(this::mapFinding).single();
	}

	// ---- diagnoses ----

	public void insertDiagnosis(UUID id, UUID recordId, UUID encounterId, Integer toothCode, String description,
			String status, UUID supersedesId, UUID createdBy) {
		jdbc.sql("""
				INSERT INTO clinical_diagnosis (id, record_id, encounter_id, tooth_code, description, status,
				       supersedes_id, created_by)
				VALUES (:id, :recordId, :encounterId, :tooth, :description, :status, :supersedes, :createdBy)""")
				.param("id", id).param("recordId", recordId).param("encounterId", encounterId)
				.param("tooth", toothCode, Types.SMALLINT).param("description", description)
				.param("status", status).param("supersedes", supersedesId, Types.OTHER)
				.param("createdBy", createdBy).update();
	}

	public Optional<DiagnosisEntry> diagnosis(UUID recordId, UUID id) {
		return jdbc.sql(DIAGNOSIS_SELECT + " WHERE d.id = :id AND d.record_id = :recordId")
				.param("id", id).param("recordId", recordId).query(this::mapDiagnosis).optional();
	}

	public boolean diagnosisSuperseded(UUID id) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical_diagnosis WHERE supersedes_id = :id)")
				.param("id", id).query(Boolean.class).single();
	}

	/** Current (not superseded) diagnoses, newest first; {@code status} null means any. */
	public List<DiagnosisEntry> currentDiagnoses(UUID recordId, String status) {
		String filter = status == null ? "" : " AND d.status = :status";
		var spec = jdbc.sql(DIAGNOSIS_SELECT + " " + """
				 WHERE d.record_id = :recordId
				   AND NOT EXISTS (SELECT 1 FROM clinical_diagnosis s WHERE s.supersedes_id = d.id)""" + filter
				+ " ORDER BY d.created_at DESC, d.id").param("recordId", recordId);
		if (status != null) {
			spec = spec.param("status", status);
		}
		return spec.query(this::mapDiagnosis).list();
	}

	/** The whole supersession chain that contains {@code id}, oldest first. */
	public List<DiagnosisEntry> diagnosisChain(UUID recordId, UUID id) {
		return jdbc.sql(DIAGNOSIS_SELECT + " " + """
				 WHERE d.record_id = :recordId AND d.id IN (
				     WITH RECURSIVE back(id, supersedes_id) AS (
				         SELECT id, supersedes_id FROM clinical_diagnosis WHERE id = :id AND record_id = :recordId
				         UNION ALL
				         SELECT x.id, x.supersedes_id FROM clinical_diagnosis x JOIN back b ON x.id = b.supersedes_id),
				     fwd(id) AS (
				         SELECT id FROM clinical_diagnosis WHERE id = :id AND record_id = :recordId
				         UNION ALL
				         SELECT x.id FROM clinical_diagnosis x JOIN fwd f ON x.supersedes_id = f.id)
				     SELECT id FROM back UNION SELECT id FROM fwd)
				 ORDER BY d.created_at, d.id""")
				.param("recordId", recordId).param("id", id).query(this::mapDiagnosis).list();
	}

	// ---- mappers ----

	private ToothCondition mapCondition(ResultSet rs, int n) throws SQLException {
		return new ToothCondition(rs.getString("code"), rs.getString("name"), rs.getString("applies_to"),
				rs.getString("category"), rs.getBoolean("validated"));
	}

	private ToothFindingEntry mapFinding(ResultSet rs, int n) throws SQLException {
		return new ToothFindingEntry(rs.getObject("id", UUID.class), rs.getInt("tooth_code"), rs.getString("surface"),
				rs.getString("condition_code"), rs.getString("condition_name"), rs.getString("notes"),
				rs.getObject("encounter_id", UUID.class), rs.getObject("supersedes_id", UUID.class),
				rs.getObject("created_at", OffsetDateTime.class).toInstant(),
				new Author(rs.getObject("created_by", UUID.class), rs.getString("author_name")));
	}

	private DiagnosisEntry mapDiagnosis(ResultSet rs, int n) throws SQLException {
		int tooth = rs.getInt("tooth_code");
		Integer toothCode = rs.wasNull() ? null : tooth;
		return new DiagnosisEntry(rs.getObject("id", UUID.class), toothCode, rs.getString("description"),
				rs.getString("status"), rs.getObject("encounter_id", UUID.class),
				rs.getObject("supersedes_id", UUID.class), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
				new Author(rs.getObject("created_by", UUID.class), rs.getString("author_name")));
	}
}
