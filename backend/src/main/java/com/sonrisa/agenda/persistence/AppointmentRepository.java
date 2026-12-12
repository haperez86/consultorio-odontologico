package com.sonrisa.agenda.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.agenda.domain.Appointment;
import com.sonrisa.agenda.domain.AppointmentEvent;
import com.sonrisa.agenda.domain.AppointmentStatus;
import com.sonrisa.agenda.domain.Reminder;

/** SQL access to {@code appointment}, {@code appointment_event} and {@code appointment_reminder}. */
@Repository
public class AppointmentRepository {

	private static final String COLUMNS = """
			id, patient_id, service_id, reason, starts_at, ends_at, status, admin_notes, checked_in_at, started_at,
			completed_at, cancelled_at, cancellation_reason, rescheduled_from_id, rescheduled_to_id, created_at,
			updated_at""";

	private static final String REMINDER_COLUMNS = """
			id, appointment_id, status, blocked_reason, scheduled_for, simulated_at, message_preview""";

	private final JdbcClient jdbc;

	AppointmentRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ---- appointments -----------------------------------------------------------------------------

	public void insert(UUID id, UUID patientId, UUID serviceId, String reason, Instant startsAt, Instant endsAt,
			String adminNotes, UUID rescheduledFromId, UUID createdBy) {
		jdbc.sql("""
				INSERT INTO appointment (id, patient_id, service_id, reason, starts_at, ends_at, status, admin_notes,
				                         rescheduled_from_id, created_by)
				VALUES (:id, :patientId, :serviceId, :reason, :startsAt, :endsAt, 'PROGRAMADA', :notes, :fromId,
				        :createdBy)""")
				.param("id", id)
				.param("patientId", patientId)
				.param("serviceId", serviceId, Types.OTHER)
				.param("reason", reason, Types.VARCHAR)
				.param("startsAt", utc(startsAt))
				.param("endsAt", utc(endsAt))
				.param("notes", adminNotes, Types.VARCHAR)
				.param("fromId", rescheduledFromId, Types.OTHER)
				.param("createdBy", createdBy)
				.update();
	}

	public Optional<Appointment> find(UUID id) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM appointment WHERE id = :id").param("id", id)
				.query(this::map).optional();
	}

	/** Loads and row-locks the appointment, serializing concurrent changes to the same appointment. */
	public Optional<Appointment> findForUpdate(UUID id) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM appointment WHERE id = :id FOR UPDATE").param("id", id)
				.query(this::map).optional();
	}

	public List<Appointment> list(Instant from, Instant to, AppointmentStatus status, UUID patientId) {
		StringBuilder sql = new StringBuilder("SELECT " + COLUMNS
				+ " FROM appointment WHERE starts_at >= :from AND starts_at < :to");
		Map<String, Object> params = new HashMap<>();
		params.put("from", utc(from));
		params.put("to", utc(to));
		if (status != null) {
			sql.append(" AND status = :status");
			params.put("status", status.name());
		}
		if (patientId != null) {
			sql.append(" AND patient_id = :patientId");
			params.put("patientId", patientId);
		}
		sql.append(" ORDER BY starts_at, id");
		return jdbc.sql(sql.toString()).params(params).query(this::map).list();
	}

	public int updateDetails(UUID id, UUID serviceId, String reason, String adminNotes) {
		return jdbc.sql("""
				UPDATE appointment SET service_id = :serviceId, reason = :reason, admin_notes = :notes,
				       updated_at = now()
				WHERE id = :id""")
				.param("id", id)
				.param("serviceId", serviceId, Types.OTHER)
				.param("reason", reason, Types.VARCHAR)
				.param("notes", adminNotes, Types.VARCHAR)
				.update();
	}

	/** Moves the appointment to {@code to} only if it is still in {@code expected}; returns the rows changed. */
	public int transition(UUID id, AppointmentStatus expected, AppointmentStatus to, Instant now, String reason) {
		String stamp = switch (to) {
			case EN_RECEPCION -> ", checked_in_at = :now";
			case EN_ATENCION -> ", started_at = :now";
			case COMPLETADA -> ", completed_at = :now";
			case CANCELADA -> ", cancelled_at = :now, cancellation_reason = :reason";
			default -> "";
		};
		var spec = jdbc.sql("UPDATE appointment SET status = :to, updated_at = now()" + stamp
				+ " WHERE id = :id AND status = :expected")
				.param("id", id).param("to", to.name()).param("expected", expected.name());
		if (!stamp.isEmpty()) {
			spec = spec.param("now", utc(now));
		}
		if (to == AppointmentStatus.CANCELADA) {
			spec = spec.param("reason", reason);
		}
		return spec.update();
	}

	public int linkRescheduledTo(UUID id, UUID newId) {
		return jdbc.sql("UPDATE appointment SET rescheduled_to_id = :newId, updated_at = now() WHERE id = :id")
				.param("id", id).param("newId", newId).update();
	}

	// ---- reminders --------------------------------------------------------------------------------

	public void insertReminder(UUID id, UUID appointmentId, Instant scheduledFor) {
		jdbc.sql("""
				INSERT INTO appointment_reminder (id, appointment_id, status, scheduled_for)
				VALUES (:id, :appointmentId, 'SCHEDULED', :scheduledFor)""")
				.param("id", id).param("appointmentId", appointmentId).param("scheduledFor", utc(scheduledFor))
				.update();
	}

	/** The reminder in force of each appointment, or its latest cancelled one when none is in force. */
	public Map<UUID, Reminder> remindersOf(Collection<UUID> appointmentIds) {
		if (appointmentIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Reminder> result = new HashMap<>();
		jdbc.sql("SELECT DISTINCT ON (appointment_id) " + REMINDER_COLUMNS
				+ " FROM appointment_reminder WHERE appointment_id IN (:ids)"
				+ " ORDER BY appointment_id, (status = 'CANCELLED'), created_at DESC, id")
				.param("ids", appointmentIds).query(this::mapReminder).list()
				.forEach(r -> result.put(r.appointmentId(), r));
		return result;
	}

	public Optional<Reminder> activeReminder(UUID appointmentId) {
		return jdbc.sql("SELECT " + REMINDER_COLUMNS
				+ " FROM appointment_reminder WHERE appointment_id = :id AND status <> 'CANCELLED'")
				.param("id", appointmentId).query(this::mapReminder).optional();
	}

	public int cancelActiveReminder(UUID appointmentId) {
		return jdbc.sql("""
				UPDATE appointment_reminder SET status = 'CANCELLED', updated_at = now()
				WHERE appointment_id = :id AND status <> 'CANCELLED'""")
				.param("id", appointmentId).update();
	}

	public int markReminder(UUID id, String status, String blockedReason, Instant simulatedAt, String preview) {
		return jdbc.sql("""
				UPDATE appointment_reminder SET status = :status, blocked_reason = :blocked, simulated_at = :at,
				       message_preview = :preview, updated_at = now()
				WHERE id = :id AND status = 'SCHEDULED'""")
				.param("id", id).param("status", status)
				.param("blocked", blockedReason, Types.VARCHAR)
				.param("at", utc(simulatedAt))
				.param("preview", preview, Types.VARCHAR)
				.update();
	}

	/** Appointments with a due SCHEDULED reminder that can still be simulated, oldest first. */
	public List<UUID> dueReminderAppointmentIds(Instant now, int limit) {
		return jdbc.sql("""
				SELECT r.appointment_id FROM appointment_reminder r JOIN appointment a ON a.id = r.appointment_id
				WHERE r.status = 'SCHEDULED' AND r.scheduled_for <= :now
				  AND a.status IN ('PROGRAMADA', 'PENDIENTE_CONFIRMACION')
				ORDER BY r.scheduled_for, r.id LIMIT :limit""")
				.param("now", utc(now)).param("limit", limit).query(UUID.class).list();
	}

	// ---- events -----------------------------------------------------------------------------------

	public void insertEvent(UUID appointmentId, String eventType, AppointmentStatus fromStatus,
			AppointmentStatus toStatus, Instant fromStartsAt, Instant fromEndsAt, Instant toStartsAt,
			Instant toEndsAt, String reason, UUID actorUserId) {
		jdbc.sql("""
				INSERT INTO appointment_event (id, appointment_id, event_type, from_status, to_status, from_starts_at,
				                               from_ends_at, to_starts_at, to_ends_at, reason, actor_user_id)
				VALUES (:id, :appointmentId, :type, :fromStatus, :toStatus, :fromStarts, :fromEnds, :toStarts,
				        :toEnds, :reason, :actor)""")
				.param("id", UUID.randomUUID())
				.param("appointmentId", appointmentId)
				.param("type", eventType)
				.param("fromStatus", fromStatus == null ? null : fromStatus.name(), Types.VARCHAR)
				.param("toStatus", toStatus == null ? null : toStatus.name(), Types.VARCHAR)
				.param("fromStarts", utc(fromStartsAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("fromEnds", utc(fromEndsAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("toStarts", utc(toStartsAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("toEnds", utc(toEndsAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("reason", reason, Types.VARCHAR)
				.param("actor", actorUserId, Types.OTHER)
				.update();
	}

	public List<AppointmentEvent> events(UUID appointmentId) {
		return jdbc.sql("""
				SELECT e.id, e.event_type, e.from_status, e.to_status, e.from_starts_at, e.from_ends_at,
				       e.to_starts_at, e.to_ends_at, e.reason, u.display_name AS actor_name, e.occurred_at
				FROM appointment_event e LEFT JOIN app_user u ON u.id = e.actor_user_id
				WHERE e.appointment_id = :id ORDER BY e.seq""")
				.param("id", appointmentId).query(this::mapEvent).list();
	}

	// ---- dashboard --------------------------------------------------------------------------------

	public Map<AppointmentStatus, Long> countByStatus(Instant from, Instant to) {
		Map<AppointmentStatus, Long> counts = new EnumMap<>(AppointmentStatus.class);
		jdbc.sql("""
				SELECT status, count(*) AS n FROM appointment WHERE starts_at >= :from AND starts_at < :to
				GROUP BY status""")
				.param("from", utc(from)).param("to", utc(to))
				.query((rs, row) -> {
					counts.put(AppointmentStatus.valueOf(rs.getString("status")), rs.getLong("n"));
					return null;
				}).list();
		return counts;
	}

	public long countPendingConfirmation(Instant now) {
		return jdbc.sql("SELECT count(*) FROM appointment WHERE status = 'PENDIENTE_CONFIRMACION' AND ends_at >= :now")
				.param("now", utc(now)).query(Long.class).single();
	}

	public List<Appointment> pendingConfirmation(Instant now, int limit) {
		return jdbc.sql("SELECT " + COLUMNS + """
				 FROM appointment WHERE status = 'PENDIENTE_CONFIRMACION' AND ends_at >= :now
				ORDER BY starts_at, id LIMIT :limit""")
				.param("now", utc(now)).param("limit", limit).query(this::map).list();
	}

	/** Upcoming appointments still waiting for a response whose reminder was blocked. */
	public long countFutureBlockedReminders(Instant now) {
		return jdbc.sql("""
				SELECT count(*) FROM appointment a JOIN appointment_reminder r ON r.appointment_id = a.id
				WHERE r.status = 'BLOCKED' AND a.starts_at >= :now
				  AND a.status IN ('PROGRAMADA', 'PENDIENTE_CONFIRMACION')""")
				.param("now", utc(now)).query(Long.class).single();
	}

	// ---- mapping ----------------------------------------------------------------------------------

	private static OffsetDateTime utc(Instant instant) {
		return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private Appointment map(ResultSet rs, int row) throws SQLException {
		return new Appointment(rs.getObject("id", UUID.class), rs.getObject("patient_id", UUID.class),
				rs.getObject("service_id", UUID.class), rs.getString("reason"), instant(rs, "starts_at"),
				instant(rs, "ends_at"), AppointmentStatus.valueOf(rs.getString("status")), rs.getString("admin_notes"),
				instant(rs, "checked_in_at"), instant(rs, "started_at"), instant(rs, "completed_at"),
				instant(rs, "cancelled_at"), rs.getString("cancellation_reason"),
				rs.getObject("rescheduled_from_id", UUID.class), rs.getObject("rescheduled_to_id", UUID.class),
				instant(rs, "created_at"), instant(rs, "updated_at"));
	}

	private Reminder mapReminder(ResultSet rs, int row) throws SQLException {
		return new Reminder(rs.getObject("id", UUID.class), rs.getObject("appointment_id", UUID.class),
				rs.getString("status"), rs.getString("blocked_reason"), instant(rs, "scheduled_for"),
				instant(rs, "simulated_at"), rs.getString("message_preview"));
	}

	private AppointmentEvent mapEvent(ResultSet rs, int row) throws SQLException {
		return new AppointmentEvent(rs.getObject("id", UUID.class), rs.getString("event_type"),
				status(rs.getString("from_status")), status(rs.getString("to_status")), instant(rs, "from_starts_at"),
				instant(rs, "from_ends_at"), instant(rs, "to_starts_at"), instant(rs, "to_ends_at"),
				rs.getString("reason"), rs.getString("actor_name"), instant(rs, "occurred_at"));
	}

	private static AppointmentStatus status(String value) {
		return value == null ? null : AppointmentStatus.valueOf(value);
	}
}
