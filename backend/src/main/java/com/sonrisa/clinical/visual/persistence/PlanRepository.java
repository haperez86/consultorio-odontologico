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
import com.sonrisa.clinical.visual.domain.TreatmentPlan.ItemCounts;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanEvent;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanItem;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanRow;
import com.sonrisa.clinical.visual.domain.TreatmentPlan.PlanSummary;

/** SQL access to {@code treatment_plan}, {@code treatment_item} and {@code treatment_event}. */
@Repository
public class PlanRepository {

	private static final String PLAN_SELECT = """
			SELECT p.id, p.title, p.objective, p.alternatives, p.risks, p.status, p.version, p.created_at,
			       p.created_by, u.display_name AS author_name, p.justification, p.accepted_at, p.accepted_by,
			       a.display_name AS accepted_name
			FROM treatment_plan p JOIN app_user u ON u.id = p.created_by
			LEFT JOIN app_user a ON a.id = p.accepted_by""";

	private static final String ITEM_SELECT = """
			SELECT i.id, i.seq, i.description, i.service_id, i.tooth_code, i.surface, i.planned_sessions, i.status,
			       i.version, i.anatomical_area,
			       (SELECT count(*) FROM encounter_procedure ep WHERE ep.treatment_item_id = i.id) AS done_sessions
			FROM treatment_item i""";

	private final JdbcClient jdbc;

	PlanRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insertPlan(UUID id, UUID recordId, String title, String objective, String alternatives, String risks,
			UUID createdBy, String justification) {
		jdbc.sql("""
				INSERT INTO treatment_plan (id, record_id, title, objective, alternatives, risks, created_by, justification)
				VALUES (:id, :recordId, :title, :objective, :alternatives, :risks, :createdBy, :justification)""")
				.param("id", id).param("recordId", recordId).param("title", title)
				.param("objective", objective, Types.VARCHAR).param("alternatives", alternatives, Types.VARCHAR)
				.param("risks", risks, Types.VARCHAR).param("createdBy", createdBy)
				.param("justification", justification, Types.VARCHAR).update();
	}

	public Optional<PlanRow> plan(UUID recordId, UUID planId) {
		return jdbc.sql(PLAN_SELECT + " WHERE p.id = :id AND p.record_id = :recordId")
				.param("id", planId).param("recordId", recordId).query(this::mapPlan).optional();
	}

	public List<PlanSummary> summaries(UUID recordId, String status) {
		String filter = status == null ? "" : " AND p.status = :status";
		var spec = jdbc.sql("""
				SELECT p.id, p.title, p.status, p.created_at, p.created_by, u.display_name AS author_name,
				       (SELECT count(*) FROM treatment_item i WHERE i.plan_id = p.id) AS total,
				       (SELECT count(*) FROM treatment_item i WHERE i.plan_id = p.id AND i.status = 'PENDIENTE') AS pending,
				       (SELECT count(*) FROM treatment_item i WHERE i.plan_id = p.id AND i.status = 'EN_CURSO') AS in_progress,
				       (SELECT count(*) FROM treatment_item i WHERE i.plan_id = p.id AND i.status = 'REALIZADO') AS done,
				       (SELECT count(*) FROM treatment_item i WHERE i.plan_id = p.id AND i.status = 'CANCELADO') AS cancelled
				FROM treatment_plan p JOIN app_user u ON u.id = p.created_by
				WHERE p.record_id = :recordId""" + filter + " ORDER BY p.created_at DESC, p.id")
				.param("recordId", recordId);
		if (status != null) {
			spec = spec.param("status", status);
		}
		return spec.query((rs, n) -> new PlanSummary(rs.getObject("id", UUID.class), rs.getString("title"),
				rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
				new Author(rs.getObject("created_by", UUID.class), rs.getString("author_name")),
				new ItemCounts(rs.getInt("total"), rs.getInt("pending"), rs.getInt("in_progress"), rs.getInt("done"),
						rs.getInt("cancelled"))))
				.list();
	}

	/** Optimistic update; false when {@code version} no longer matches. */
	public boolean updatePlan(UUID recordId, UUID planId, String title, String objective, String alternatives,
			String risks, int version, String justification) {
		return jdbc.sql("""
				UPDATE treatment_plan SET title = :title, objective = :objective, alternatives = :alternatives,
				       risks = :risks, justification = :justification, version = version + 1, updated_at = now()
				WHERE id = :id AND record_id = :recordId AND version = :version""")
				.param("title", title).param("objective", objective, Types.VARCHAR)
				.param("alternatives", alternatives, Types.VARCHAR).param("risks", risks, Types.VARCHAR)
				.param("id", planId).param("recordId", recordId).param("version", version)
				.param("justification", justification, Types.VARCHAR).update() == 1;
	}

	public void accept(UUID planId, UUID actorId) {
		jdbc.sql("""
				UPDATE treatment_plan SET accepted_at = now(), accepted_by = :actor, version = version + 1,
				       updated_at = now() WHERE id = :id""")
				.param("actor", actorId).param("id", planId).update();
	}

	public void setPlanStatus(UUID planId, String status) {
		jdbc.sql("UPDATE treatment_plan SET status = :status, version = version + 1, updated_at = now() WHERE id = :id")
				.param("status", status).param("id", planId).update();
	}

	public int nextSeq(UUID planId) {
		return jdbc.sql("SELECT coalesce(max(seq), 0) + 1 FROM treatment_item WHERE plan_id = :id")
				.param("id", planId).query(Integer.class).single();
	}

	public void insertItem(UUID id, UUID planId, UUID recordId, int seq, UUID serviceId, String description,
			Integer toothCode, String surface, int plannedSessions, String anatomicalArea) {
		jdbc.sql("""
				INSERT INTO treatment_item (id, plan_id, record_id, seq, service_id, description, tooth_code, surface,
				       planned_sessions, anatomical_area)
				VALUES (:id, :planId, :recordId, :seq, :serviceId, :description, :tooth, :surface, :sessions, :area)""")
				.param("id", id).param("planId", planId).param("recordId", recordId).param("seq", seq)
				.param("serviceId", serviceId, Types.OTHER).param("description", description)
				.param("tooth", toothCode, Types.SMALLINT).param("surface", surface, Types.VARCHAR)
				.param("sessions", plannedSessions).param("area", anatomicalArea, Types.VARCHAR).update();
	}

	public Optional<PlanItem> item(UUID planId, UUID itemId) {
		return jdbc.sql(ITEM_SELECT + " WHERE i.plan_id = :planId AND i.id = :id")
				.param("planId", planId).param("id", itemId).query(this::mapItem).optional();
	}

	public List<PlanItem> items(UUID planId) {
		return jdbc.sql(ITEM_SELECT + " WHERE i.plan_id = :planId ORDER BY i.seq")
				.param("planId", planId).query(this::mapItem).list();
	}

	/** Optimistic update of a PENDIENTE item; false when the version or the status no longer matches. */
	public boolean updateItem(UUID planId, UUID itemId, UUID serviceId, String description, Integer toothCode,
			String surface, int plannedSessions, int version, String anatomicalArea) {
		return jdbc.sql("""
				UPDATE treatment_item SET service_id = :serviceId, description = :description, tooth_code = :tooth,
				       surface = :surface, planned_sessions = :sessions, anatomical_area = :area, version = version + 1, updated_at = now()
				WHERE id = :id AND plan_id = :planId AND version = :version AND status = 'PENDIENTE'""")
				.param("serviceId", serviceId, Types.OTHER).param("description", description)
				.param("tooth", toothCode, Types.SMALLINT).param("surface", surface, Types.VARCHAR)
				.param("sessions", plannedSessions).param("id", itemId).param("planId", planId)
				.param("version", version).param("area", anatomicalArea, Types.VARCHAR).update() == 1;
	}

	public void setItemStatus(UUID itemId, String status) {
		jdbc.sql("UPDATE treatment_item SET status = :status, version = version + 1, updated_at = now() WHERE id = :id")
				.param("status", status).param("id", itemId).update();
	}

	public void insertEvent(UUID recordId, UUID planId, UUID itemId, String eventType, String fromStatus,
			String toStatus, UUID encounterId, UUID actorId) {
		insertEvent(recordId, planId, itemId, eventType, fromStatus, toStatus, encounterId, actorId, null);
	}

	public void insertEvent(UUID recordId, UUID planId, UUID itemId, String eventType, String fromStatus,
			String toStatus, UUID encounterId, UUID actorId, String reason) {
		jdbc.sql("""
				INSERT INTO treatment_event (id, record_id, plan_id, item_id, event_type, from_status, to_status,
				       encounter_id, actor_user_id, reason)
				VALUES (:id, :recordId, :planId, :itemId, :type, :from, :to, :encounterId, :actor, :reason)""")
				.param("id", UUID.randomUUID()).param("recordId", recordId).param("planId", planId)
				.param("itemId", itemId, Types.OTHER).param("type", eventType).param("from", fromStatus, Types.VARCHAR)
				.param("to", toStatus, Types.VARCHAR).param("encounterId", encounterId, Types.OTHER)
				.param("actor", actorId).param("reason", reason, Types.VARCHAR).update();
	}

	public List<PlanEvent> events(UUID planId) {
		return jdbc.sql("""
				SELECT e.event_type, e.item_id, e.from_status, e.to_status, e.encounter_id, e.occurred_at,
				       e.actor_user_id, u.display_name AS actor_name, e.reason
				FROM treatment_event e JOIN app_user u ON u.id = e.actor_user_id
				WHERE e.plan_id = :planId ORDER BY e.seq""").param("planId", planId)
				.query((rs, n) -> new PlanEvent(rs.getString("event_type"), rs.getObject("item_id", UUID.class),
						rs.getString("from_status"), rs.getString("to_status"), rs.getObject("encounter_id", UUID.class),
						rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
						new Author(rs.getObject("actor_user_id", UUID.class), rs.getString("actor_name")),
						rs.getString("reason")))
				.list();
	}

	private PlanRow mapPlan(ResultSet rs, int n) throws SQLException {
		return new PlanRow(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("objective"),
				rs.getString("alternatives"), rs.getString("risks"), rs.getString("status"), rs.getInt("version"),
				rs.getObject("created_at", OffsetDateTime.class).toInstant(),
				new Author(rs.getObject("created_by", UUID.class), rs.getString("author_name")),
				rs.getString("justification"), instant(rs, "accepted_at"),
				rs.getObject("accepted_by") == null ? null
						: new Author(rs.getObject("accepted_by", UUID.class), rs.getString("accepted_name")));
	}

	private static java.time.Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private PlanItem mapItem(ResultSet rs, int n) throws SQLException {
		int tooth = rs.getInt("tooth_code");
		Integer toothCode = rs.wasNull() ? null : tooth;
		return new PlanItem(rs.getObject("id", UUID.class), rs.getInt("seq"), rs.getString("description"),
				rs.getObject("service_id", UUID.class), null, toothCode, rs.getString("surface"),
				rs.getInt("planned_sessions"), rs.getInt("done_sessions"), rs.getString("status"), rs.getInt("version"), rs.getString("anatomical_area"));
	}
}
