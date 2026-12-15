package com.sonrisa.clinical.core.persistence;

import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.clinical.core.domain.ClinicalCommands.AllergyInput;
import com.sonrisa.clinical.core.domain.ClinicalCommands.AnamnesisInput;
import com.sonrisa.clinical.core.domain.ClinicalCommands.MedicationInput;
import com.sonrisa.clinical.core.domain.ClinicalViews.Allergy;
import com.sonrisa.clinical.core.domain.ClinicalViews.Anamnesis;
import com.sonrisa.clinical.core.domain.ClinicalViews.Counts;
import com.sonrisa.clinical.core.domain.ClinicalViews.Medication;

/** SQL access to the record, anamnesis, allergies and medications. */
@Repository
public class ClinicalRecordRepository {

	private static final String ANAMNESIS_SELECT = """
			SELECT a.id, a.version, a.chief_complaint, a.current_illness, a.medical_history, a.surgical_history,
			       a.family_history, a.dental_history, a.habits, a.occupation, a.conditions, a.pregnancy_weeks,
			       a.encounter_id, a.created_at, u.id AS au_id, u.display_name AS au_name
			FROM clinical_anamnesis a JOIN app_user u ON u.id = a.created_by""";

	private final JdbcClient jdbc;

	ClinicalRecordRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Patient status, or empty when the patient does not exist. */
	public Optional<String> patientStatus(UUID patientId) {
		return jdbc.sql("SELECT status FROM patient WHERE id = :id").param("id", patientId).query(String.class)
				.optional();
	}

	public record RecordRow(UUID id, Instant openedAt, String number, String numberSource) {
	}

	public Optional<RecordRow> findRecord(UUID patientId) {
		return jdbc.sql("SELECT id, opened_at, record_number, record_number_source FROM clinical_record WHERE patient_id = :p")
				.param("p", patientId)
				.query((rs, n) -> new RecordRow(Rows.uuid(rs, "id"), Rows.instant(rs, "opened_at"), rs.getString("record_number"),
						rs.getString("record_number_source")))
				.optional();
	}

	/**
	 * Inserts the record with the next automatic number (HC-000001...); returns false when it already existed (concurrent
	 * open). The database audits the assignment in the same statement.
	 */
	public boolean insertRecord(UUID id, UUID patientId, UUID openedBy) {
		return jdbc.sql("""
				INSERT INTO clinical_record (id, patient_id, opened_by, record_number, record_number_source, record_number_set_at,
				                             record_number_set_by)
				SELECT :id, :p, :by, next_clinical_record_number(), 'SEQUENCE', now(), :by
				WHERE NOT EXISTS (SELECT 1 FROM clinical_record WHERE patient_id = :p)
				ON CONFLICT (patient_id) DO NOTHING""")
				.param("id", id).param("p", patientId).param("by", openedBy).update() == 1;
	}

	public String nextSequenceNumber() {
		return jdbc.sql("SELECT next_clinical_record_number()").query(String.class).single();
	}

	/** The single permitted NULL to number transition; returns false when the record already has its number. */
	public boolean assignNumber(UUID recordId, String number, String source, UUID by) {
		return jdbc.sql("""
				UPDATE clinical_record SET record_number = :n, record_number_source = :s, record_number_set_at = now(),
				       record_number_set_by = :by WHERE id = :id AND record_number IS NULL""")
				.param("n", number).param("s", source).param("by", by).param("id", recordId).update() == 1;
	}

	public Counts counts(UUID recordId) {
		return jdbc.sql("""
				SELECT (SELECT count(*) FROM clinical_encounter WHERE record_id = :r) AS encounters,
				       (SELECT count(*) FROM clinical_diagnosis d WHERE d.record_id = :r AND d.status = 'ACTIVE'
				            AND NOT EXISTS (SELECT 1 FROM clinical_diagnosis s WHERE s.supersedes_id = d.id)) AS diagnoses,
				       (SELECT count(*) FROM treatment_item WHERE record_id = :r AND status IN ('PENDIENTE', 'EN_CURSO')) AS items""")
				.param("r", recordId)
				.query((rs, n) -> new Counts(rs.getLong("encounters"), rs.getLong("diagnoses"), rs.getLong("items")))
				.single();
	}

	// ---- anamnesis ----

	public Optional<Anamnesis> currentAnamnesis(UUID recordId) {
		return jdbc.sql(ANAMNESIS_SELECT + " WHERE a.record_id = :r ORDER BY a.version DESC LIMIT 1")
				.param("r", recordId).query(this::anamnesis).optional();
	}

	public List<Anamnesis> anamnesisHistory(UUID recordId) {
		return jdbc.sql(ANAMNESIS_SELECT + " WHERE a.record_id = :r ORDER BY a.version DESC")
				.param("r", recordId).query(this::anamnesis).list();
	}

	public void insertAnamnesis(UUID id, UUID recordId, AnamnesisInput in, UUID author) {
		jdbc.sql("""
				INSERT INTO clinical_anamnesis (id, record_id, version, chief_complaint, current_illness,
				    medical_history, surgical_history, family_history, dental_history, habits, occupation,
				    conditions, pregnancy_weeks, encounter_id, created_by)
				VALUES (:id, :r, (SELECT COALESCE(MAX(version), 0) + 1 FROM clinical_anamnesis WHERE record_id = :r),
				    :cc, :ci, :mh, :sh, :fh, :dh, :hb, :oc, :cond, :pw, :enc, :by)""")
				.param("id", id).param("r", recordId)
				.param("cc", in.chiefComplaint()).param("ci", in.currentIllness()).param("mh", in.medicalHistory())
				.param("sh", in.surgicalHistory()).param("fh", in.familyHistory()).param("dh", in.dentalHistory())
				.param("hb", in.habits()).param("oc", in.occupation())
				.param("cond", in.conditions().toArray(String[]::new))
				.param("pw", in.pregnancyWeeks()).param("enc", in.encounterId()).param("by", author).update();
	}

	public Anamnesis anamnesis(UUID recordId, UUID id) {
		return jdbc.sql(ANAMNESIS_SELECT + " WHERE a.id = :id AND a.record_id = :r").param("id", id)
				.param("r", recordId).query(this::anamnesis).single();
	}

	private Anamnesis anamnesis(java.sql.ResultSet rs, int n) throws SQLException {
		Array array = rs.getArray("conditions");
		List<String> conditions = array == null ? List.of() : Arrays.asList((String[]) array.getArray());
		return new Anamnesis(Rows.uuid(rs, "id"), rs.getInt("version"), rs.getString("chief_complaint"),
				rs.getString("current_illness"), rs.getString("medical_history"), rs.getString("surgical_history"),
				rs.getString("family_history"), rs.getString("dental_history"), rs.getString("habits"),
				rs.getString("occupation"), conditions, Rows.integer(rs, "pregnancy_weeks"),
				Rows.uuid(rs, "encounter_id"), Rows.instant(rs, "created_at"), Rows.author(rs, "au"));
	}

	// ---- allergies ----

	private static final String ALLERGY_SELECT = """
			SELECT a.id, a.substance, a.reaction, a.notes, a.created_at, a.ended_at, a.end_reason,
			       u.id AS au_id, u.display_name AS au_name
			FROM clinical_allergy a JOIN app_user u ON u.id = a.created_by""";

	public List<Allergy> allergies(UUID recordId, Boolean active) {
		String filter = active == null ? "" : active ? " AND a.ended_at IS NULL" : " AND a.ended_at IS NOT NULL";
		return jdbc.sql(ALLERGY_SELECT + " WHERE a.record_id = :r" + filter + " ORDER BY a.created_at DESC, a.id")
				.param("r", recordId).query(this::allergy).list();
	}

	public Allergy allergy(UUID recordId, UUID id) {
		return jdbc.sql(ALLERGY_SELECT + " WHERE a.id = :id AND a.record_id = :r").param("id", id)
				.param("r", recordId).query(this::allergy).optional().orElse(null);
	}

	public void insertAllergy(UUID id, UUID recordId, AllergyInput in, UUID author) {
		jdbc.sql("""
				INSERT INTO clinical_allergy (id, record_id, substance, reaction, notes, created_by)
				VALUES (:id, :r, :s, :re, :n, :by)""")
				.param("id", id).param("r", recordId).param("s", in.substance()).param("re", in.reaction())
				.param("n", in.notes()).param("by", author).update();
	}

	public boolean endAllergy(UUID recordId, UUID id, UUID by, String reason) {
		return jdbc.sql("""
				UPDATE clinical_allergy SET ended_at = now(), ended_by = :by, end_reason = :reason
				WHERE id = :id AND record_id = :r AND ended_at IS NULL""")
				.param("by", by).param("reason", reason).param("id", id).param("r", recordId).update() == 1;
	}

	private Allergy allergy(java.sql.ResultSet rs, int n) throws SQLException {
		return new Allergy(Rows.uuid(rs, "id"), rs.getString("substance"), rs.getString("reaction"),
				rs.getString("notes"), Rows.instant(rs, "created_at"), Rows.author(rs, "au"),
				Rows.instant(rs, "ended_at"), rs.getString("end_reason"));
	}

	// ---- medications ----

	private static final String MEDICATION_SELECT = """
			SELECT m.id, m.name, m.dose, m.notes, m.created_at, m.ended_at, m.end_reason,
			       u.id AS au_id, u.display_name AS au_name
			FROM clinical_medication m JOIN app_user u ON u.id = m.created_by""";

	public List<Medication> medications(UUID recordId, Boolean active) {
		String filter = active == null ? "" : active ? " AND m.ended_at IS NULL" : " AND m.ended_at IS NOT NULL";
		return jdbc.sql(MEDICATION_SELECT + " WHERE m.record_id = :r" + filter + " ORDER BY m.created_at DESC, m.id")
				.param("r", recordId).query(this::medication).list();
	}

	public Medication medication(UUID recordId, UUID id) {
		return jdbc.sql(MEDICATION_SELECT + " WHERE m.id = :id AND m.record_id = :r").param("id", id)
				.param("r", recordId).query(this::medication).optional().orElse(null);
	}

	public void insertMedication(UUID id, UUID recordId, MedicationInput in, UUID author) {
		jdbc.sql("""
				INSERT INTO clinical_medication (id, record_id, name, dose, notes, created_by)
				VALUES (:id, :r, :nm, :d, :n, :by)""")
				.param("id", id).param("r", recordId).param("nm", in.name()).param("d", in.dose())
				.param("n", in.notes()).param("by", author).update();
	}

	public boolean endMedication(UUID recordId, UUID id, UUID by, String reason) {
		return jdbc.sql("""
				UPDATE clinical_medication SET ended_at = now(), ended_by = :by, end_reason = :reason
				WHERE id = :id AND record_id = :r AND ended_at IS NULL""")
				.param("by", by).param("reason", reason).param("id", id).param("r", recordId).update() == 1;
	}

	private Medication medication(java.sql.ResultSet rs, int n) throws SQLException {
		return new Medication(Rows.uuid(rs, "id"), rs.getString("name"), rs.getString("dose"), rs.getString("notes"),
				Rows.instant(rs, "created_at"), Rows.author(rs, "au"), Rows.instant(rs, "ended_at"),
				rs.getString("end_reason"));
	}
}
