package com.sonrisa.clinical.core.persistence;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.clinical.core.domain.ClinicalCommands.EncounterEdit;
import com.sonrisa.clinical.core.domain.ClinicalCommands.ExamInput;
import com.sonrisa.clinical.core.domain.ClinicalCommands.ProcedureInput;
import com.sonrisa.clinical.core.domain.ClinicalViews.Addendum;
import com.sonrisa.clinical.core.domain.ClinicalViews.AppointmentOption;
import com.sonrisa.clinical.core.domain.ClinicalViews.DiagnosisEntry;
import com.sonrisa.clinical.core.domain.ClinicalViews.EncounterDetail;
import com.sonrisa.clinical.core.domain.ClinicalViews.EncounterSummary;
import com.sonrisa.clinical.core.domain.ClinicalViews.Exam;
import com.sonrisa.clinical.core.domain.ClinicalViews.Procedure;
import com.sonrisa.clinical.core.domain.ClinicalViews.ToothFindingEntry;

/**
 * SQL access to encounters, exams, procedures and the plan items a procedure moves. Diagnoses and tooth findings
 * are only READ here (another module writes them).
 */
@Repository
public class EncounterRepository {

	private static final String SUMMARY_SELECT = """
			SELECT e.id, e.status, e.started_at, e.reason, e.closed_at, e.appointment_id,
			       p.id AS pr_id, p.display_name AS pr_name
			FROM clinical_encounter e JOIN app_user p ON p.id = e.professional_id""";

	private final JdbcClient jdbc;

	EncounterRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ---- encounters ----

	public Optional<EncounterSummary> findOpen(UUID recordId) {
		return jdbc.sql(SUMMARY_SELECT + " WHERE e.record_id = :r AND e.status = 'OPEN'").param("r", recordId)
				.query(this::summary).optional();
	}

	public Optional<java.time.Instant> lastStartedAt(UUID recordId) {
		return jdbc.sql("SELECT started_at FROM clinical_encounter WHERE record_id = :r ORDER BY started_at DESC LIMIT 1")
				.param("r", recordId).query((rs, n) -> Rows.instant(rs, "started_at")).optional();
	}

	public List<EncounterSummary> page(UUID recordId, int limit, long offset) {
		return jdbc.sql(SUMMARY_SELECT + " WHERE e.record_id = :r ORDER BY e.started_at DESC, e.id LIMIT :l OFFSET :o")
				.param("r", recordId).param("l", limit).param("o", offset).query(this::summary).list();
	}

	public long count(UUID recordId) {
		return jdbc.sql("SELECT count(*) FROM clinical_encounter WHERE record_id = :r").param("r", recordId)
				.query(Long.class).single();
	}

	/** Appointment of this patient: {@code status}, or empty when it does not belong to the patient. */
	public Optional<String> appointmentStatus(UUID patientId, UUID appointmentId) {
		return jdbc.sql("SELECT status FROM appointment WHERE id = :a AND patient_id = :p").param("a", appointmentId)
				.param("p", patientId).query(String.class).optional();
	}

	/** Appointments of this patient that are in attention and have no encounter yet, oldest first. */
	public List<AppointmentOption> appointmentOptions(UUID patientId) {
		return jdbc.sql("""
				SELECT a.id, a.starts_at, s.name FROM appointment a LEFT JOIN service s ON s.id = a.service_id
				WHERE a.patient_id = :p AND a.status = 'EN_ATENCION'
				  AND NOT EXISTS (SELECT 1 FROM clinical_encounter e WHERE e.appointment_id = a.id)
				ORDER BY a.starts_at""").param("p", patientId)
				.query((rs, n) -> new AppointmentOption(rs.getObject("id", UUID.class),
						rs.getObject("starts_at", java.time.OffsetDateTime.class).toInstant(), rs.getString("name")))
				.list();
	}

	public boolean appointmentHasEncounter(UUID appointmentId) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM clinical_encounter WHERE appointment_id = :a)")
				.param("a", appointmentId).query(Boolean.class).single();
	}

	public void insert(UUID id, UUID recordId, UUID appointmentId, UUID professionalId, String reason) {
		jdbc.sql("""
				INSERT INTO clinical_encounter (id, record_id, appointment_id, professional_id, reason)
				VALUES (:id, :r, :a, :pr, :reason)""")
				.param("id", id).param("r", recordId).param("a", appointmentId).param("pr", professionalId)
				.param("reason", reason).update();
	}

	public boolean update(UUID recordId, UUID id, EncounterEdit in) {
		return jdbc.sql("""
				UPDATE clinical_encounter SET reason = :reason, procedures_summary = :ps, findings = :f,
				    indications = :i, follow_up_plan = :fu, assessment = :as, prognosis = :pg, supplies = :su,
				    incidents = :inc, patient_response = :pres, version = version + 1, updated_at = now()
				WHERE id = :id AND record_id = :r AND status = 'OPEN' AND version = :v""")
				.param("reason", in.reason()).param("ps", in.proceduresSummary()).param("f", in.findings())
				.param("i", in.indications()).param("fu", in.followUpPlan()).param("as", in.assessment())
				.param("pg", in.prognosis()).param("su", in.supplies()).param("inc", in.incidents())
				.param("pres", in.patientResponse()).param("id", id).param("r", recordId)
				.param("v", in.version()).update() == 1;
	}

	public boolean close(UUID recordId, UUID id, UUID closedBy, int version) {
		return jdbc.sql("""
				UPDATE clinical_encounter SET status = 'CLOSED', closed_at = now(), closed_by = :by,
				    version = version + 1, updated_at = now()
				WHERE id = :id AND record_id = :r AND status = 'OPEN' AND version = :v""")
				.param("by", closedBy).param("id", id).param("r", recordId).param("v", version).update() == 1;
	}

	/** Text of the draft, for the close precondition. */
	public record Draft(String reason, String proceduresSummary, String findings) {
	}

	public Draft draft(UUID recordId, UUID id) {
		return jdbc.sql("SELECT reason, procedures_summary, findings FROM clinical_encounter WHERE id = :id AND record_id = :r")
				.param("id", id).param("r", recordId)
				.query((rs, n) -> new Draft(rs.getString("reason"), rs.getString("procedures_summary"),
						rs.getString("findings")))
				.single();
	}

	public EncounterDetail detail(UUID recordId, UUID id) {
		return jdbc.sql("""
				SELECT e.id, e.status, e.started_at, e.reason, e.procedures_summary, e.findings, e.indications,
				       e.follow_up_plan, e.version, e.closed_at, e.appointment_id, e.assessment, e.prognosis, e.supplies,
				       e.incidents, e.patient_response,
				       p.id AS pr_id, p.display_name AS pr_name, c.id AS cl_id, c.display_name AS cl_name
				FROM clinical_encounter e JOIN app_user p ON p.id = e.professional_id
				LEFT JOIN app_user c ON c.id = e.closed_by
				WHERE e.id = :id AND e.record_id = :r""")
				.param("id", id).param("r", recordId)
				.query((rs, n) -> new EncounterDetail(Rows.uuid(rs, "id"), rs.getString("status"),
						Rows.instant(rs, "started_at"), Rows.author(rs, "pr"), rs.getString("reason"),
						rs.getString("procedures_summary"), rs.getString("findings"), rs.getString("indications"),
						rs.getString("follow_up_plan"), rs.getInt("version"), Rows.instant(rs, "closed_at"),
						Rows.author(rs, "cl"), Rows.uuid(rs, "appointment_id"), exam(id).orElse(null),
						procedures(id), diagnoses(id), toothFindings(id), addenda(recordId, "ENCOUNTER", id),
						rs.getString("assessment"), rs.getString("prognosis"), rs.getString("supplies"),
						rs.getString("incidents"), rs.getString("patient_response")))
				.single();
	}

	private EncounterSummary summary(java.sql.ResultSet rs, int n) throws SQLException {
		return new EncounterSummary(Rows.uuid(rs, "id"), rs.getString("status"), Rows.instant(rs, "started_at"),
				Rows.author(rs, "pr"), rs.getString("reason"), Rows.instant(rs, "closed_at"),
				Rows.uuid(rs, "appointment_id"));
	}

	// ---- exam ----

	public Optional<Exam> exam(UUID encounterId) {
		return jdbc.sql("""
				SELECT x.id, x.extraoral, x.intraoral, x.tmj, x.soft_tissue, x.periodontium, x.observations,
				       x.updated_at, u.id AS au_id, u.display_name AS au_name
				FROM clinical_exam x JOIN app_user u ON u.id = x.updated_by WHERE x.encounter_id = :e""")
				.param("e", encounterId)
				.query((rs, n) -> new Exam(Rows.uuid(rs, "id"), rs.getString("extraoral"), rs.getString("intraoral"),
						rs.getString("tmj"), rs.getString("soft_tissue"), rs.getString("periodontium"),
						rs.getString("observations"), Rows.instant(rs, "updated_at"), Rows.author(rs, "au")))
				.optional();
	}

	/** Upserts the exam; returns true when the row was created. */
	public boolean upsertExam(UUID recordId, UUID encounterId, ExamInput in, UUID by) {
		return jdbc.sql("""
				INSERT INTO clinical_exam (id, record_id, encounter_id, extraoral, intraoral, tmj, soft_tissue,
				    periodontium, observations, updated_by)
				VALUES (:id, :r, :e, :ex, :in, :tmj, :st, :pe, :ob, :by)
				ON CONFLICT (encounter_id) DO UPDATE SET extraoral = EXCLUDED.extraoral, intraoral = EXCLUDED.intraoral,
				    tmj = EXCLUDED.tmj, soft_tissue = EXCLUDED.soft_tissue, periodontium = EXCLUDED.periodontium,
				    observations = EXCLUDED.observations, updated_at = now(), updated_by = EXCLUDED.updated_by
				RETURNING (xmax = 0) AS inserted""")
				.param("id", UUID.randomUUID()).param("r", recordId).param("e", encounterId)
				.param("ex", in.extraoral()).param("in", in.intraoral()).param("tmj", in.tmj())
				.param("st", in.softTissue()).param("pe", in.periodontium()).param("ob", in.observations())
				.param("by", by).query(Boolean.class).single();
	}

	// ---- procedures ----

	private static final String PROCEDURE_SELECT = """
			SELECT x.id, x.encounter_id, x.treatment_item_id, x.description, x.tooth_code, x.surface, x.notes,
			       x.completes_item, x.created_at, x.anatomical_area, u.id AS au_id, u.display_name AS au_name,
			       (SELECT p.title || ' · ' || i.description FROM treatment_item i JOIN treatment_plan p ON p.id = i.plan_id
			        WHERE i.id = x.treatment_item_id) AS item_label
			FROM encounter_procedure x JOIN app_user u ON u.id = x.created_by""";

	public List<Procedure> procedures(UUID encounterId) {
		return jdbc.sql(PROCEDURE_SELECT + " WHERE x.encounter_id = :e ORDER BY x.created_at, x.id")
				.param("e", encounterId).query(this::mapProcedure).list();
	}

	public Procedure procedure(UUID id) {
		return jdbc.sql(PROCEDURE_SELECT + " WHERE x.id = :id").param("id", id).query(this::mapProcedure).single();
	}

	public void insertProcedure(UUID id, UUID recordId, UUID encounterId, ProcedureInput in, UUID by) {
		jdbc.sql("""
				INSERT INTO encounter_procedure (id, record_id, encounter_id, treatment_item_id, description,
				    tooth_code, surface, notes, completes_item, created_by, anatomical_area)
				VALUES (:id, :r, :e, :item, :d, :t, :s, :n, :c, :by, :area)""")
				.param("id", id).param("r", recordId).param("e", encounterId).param("item", in.treatmentItemId())
				.param("d", in.description()).param("t", in.toothCode()).param("s", in.surface())
				.param("n", in.notes()).param("c", in.completesItem()).param("by", by).param("area", in.anatomicalArea())
				.update();
	}

	private Procedure mapProcedure(java.sql.ResultSet rs, int n) throws SQLException {
		return new Procedure(Rows.uuid(rs, "id"), Rows.uuid(rs, "encounter_id"), Rows.uuid(rs, "treatment_item_id"),
				rs.getString("description"), Rows.integer(rs, "tooth_code"), rs.getString("surface"),
				rs.getString("notes"), rs.getBoolean("completes_item"), Rows.instant(rs, "created_at"),
				Rows.author(rs, "au"), rs.getString("anatomical_area"), rs.getString("item_label"));
	}

	// ---- treatment plan side effects of a procedure ----

	public record ItemRef(UUID itemId, UUID planId, String itemStatus, String planStatus) {
	}

	/** Locks the item and its plan; empty when the item is not part of this record. */
	public Optional<ItemRef> lockItem(UUID recordId, UUID itemId) {
		return jdbc.sql("""
				SELECT i.id, i.plan_id, i.status AS item_status, p.status AS plan_status
				FROM treatment_item i JOIN treatment_plan p ON p.id = i.plan_id AND p.record_id = i.record_id
				WHERE i.id = :i AND i.record_id = :r FOR UPDATE OF i, p""")
				.param("i", itemId).param("r", recordId)
				.query((rs, n) -> new ItemRef(Rows.uuid(rs, "id"), Rows.uuid(rs, "plan_id"),
						rs.getString("item_status"), rs.getString("plan_status")))
				.optional();
	}

	public void setItemStatus(UUID itemId, String status) {
		jdbc.sql("UPDATE treatment_item SET status = :s, version = version + 1, updated_at = now() WHERE id = :id")
				.param("s", status).param("id", itemId).update();
	}

	public void setPlanStatus(UUID planId, String status) {
		jdbc.sql("UPDATE treatment_plan SET status = :s, version = version + 1, updated_at = now() WHERE id = :id")
				.param("s", status).param("id", planId).update();
	}

	/** True when the plan has no item left that is pending or in progress. */
	public boolean allItemsFinished(UUID planId) {
		return jdbc.sql("SELECT NOT EXISTS (SELECT 1 FROM treatment_item WHERE plan_id = :p AND status IN ('PENDIENTE', 'EN_CURSO'))")
				.param("p", planId).query(Boolean.class).single();
	}

	public void insertEvent(UUID recordId, UUID planId, UUID itemId, String type, String from, String to,
			UUID encounterId, UUID actor) {
		jdbc.sql("""
				INSERT INTO treatment_event (id, record_id, plan_id, item_id, event_type, from_status, to_status,
				    encounter_id, actor_user_id)
				VALUES (:id, :r, :p, :i, :t, :f, :to, :e, :a)""")
				.param("id", UUID.randomUUID()).param("r", recordId).param("p", planId).param("i", itemId)
				.param("t", type).param("f", from).param("to", to).param("e", encounterId).param("a", actor).update();
	}

	// ---- read-only views of data written by the odontogram/diagnosis module ----

	public List<DiagnosisEntry> diagnoses(UUID encounterId) {
		return jdbc.sql("""
				SELECT d.id, d.tooth_code, d.description, d.status, d.encounter_id, d.supersedes_id, d.created_at,
				       u.id AS au_id, u.display_name AS au_name
				FROM clinical_diagnosis d JOIN app_user u ON u.id = d.created_by
				WHERE d.encounter_id = :e ORDER BY d.created_at, d.id""")
				.param("e", encounterId)
				.query((rs, n) -> new DiagnosisEntry(Rows.uuid(rs, "id"), Rows.integer(rs, "tooth_code"),
						rs.getString("description"), rs.getString("status"), Rows.uuid(rs, "encounter_id"),
						Rows.uuid(rs, "supersedes_id"), Rows.instant(rs, "created_at"), Rows.author(rs, "au")))
				.list();
	}

	public List<ToothFindingEntry> toothFindings(UUID encounterId) {
		return jdbc.sql("""
				SELECT f.id, f.tooth_code, f.surface, f.condition_code, c.name AS condition_name, f.notes,
				       f.encounter_id, f.created_at, u.id AS au_id, u.display_name AS au_name
				FROM tooth_finding f JOIN tooth_condition c ON c.code = f.condition_code
				JOIN app_user u ON u.id = f.created_by
				WHERE f.encounter_id = :e ORDER BY f.created_at, f.id""")
				.param("e", encounterId)
				.query((rs, n) -> new ToothFindingEntry(Rows.uuid(rs, "id"), rs.getInt("tooth_code"),
						rs.getString("surface"), rs.getString("condition_code"), rs.getString("condition_name"),
						rs.getString("notes"), Rows.uuid(rs, "encounter_id"), Rows.instant(rs, "created_at"),
						Rows.author(rs, "au")))
				.list();
	}

	private List<Addendum> addenda(UUID recordId, String targetType, UUID targetId) {
		return AddendumRepository.query(jdbc, recordId, targetType, targetId);
	}
}
