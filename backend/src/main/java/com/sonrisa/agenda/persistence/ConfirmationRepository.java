package com.sonrisa.agenda.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.agenda.domain.AppointmentConfirmation;
import com.sonrisa.agenda.domain.AppointmentStatus;
import com.sonrisa.agenda.domain.ConfirmationStatus;
import com.sonrisa.agenda.domain.ConfirmationSummary;

/** SQL access to {@code appointment_confirmation} (V30). Every state change is a conditional UPDATE, so races have one winner. */
@Repository
public class ConfirmationRepository {

	private static final String COLUMNS = """
			id, appointment_id, patient_id, appointment_starts_at, token, status, status_reason, requested_at, expires_at,
			responded_at, response_message_id""";

	/** The state of the appointment a request refers to, read to validate an answer. */
	public record AppointmentState(AppointmentStatus status, Instant startsAt) {
	}

	/** A due reminder candidate: the appointment and the patient it belongs to. */
	public record Candidate(UUID appointmentId, UUID patientId, Instant startsAt) {
	}

	private final JdbcClient jdbc;

	ConfirmationRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(AppointmentConfirmation c) {
		jdbc.sql("""
				INSERT INTO appointment_confirmation (id, appointment_id, patient_id, appointment_starts_at, token, status,
				                                     requested_at, expires_at, created_at, updated_at)
				VALUES (:id, :appt, :patient, :starts, :token, 'PENDIENTE', :requested, :expires, :requested, :requested)""")
				.param("id", c.id()).param("appt", c.appointmentId()).param("patient", c.patientId())
				.param("starts", utc(c.appointmentStartsAt())).param("token", c.token())
				.param("requested", utc(c.requestedAt())).param("expires", utc(c.expiresAt())).update();
	}

	public Optional<AppointmentConfirmation> find(UUID id) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM appointment_confirmation WHERE id = :id").param("id", id)
				.query(ConfirmationRepository::map).optional();
	}

	public Optional<AppointmentConfirmation> findByToken(String token) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM appointment_confirmation WHERE token = :t").param("t", token)
				.query(ConfirmationRepository::map).optional();
	}

	/** The open request of an appointment, if any. */
	public Optional<AppointmentConfirmation> pendingOf(UUID appointmentId) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM appointment_confirmation WHERE appointment_id = :a AND status = 'PENDIENTE'")
				.param("a", appointmentId).query(ConfirmationRepository::map).optional();
	}

	public Optional<AppointmentState> appointmentState(UUID appointmentId) {
		return jdbc.sql("SELECT status, starts_at FROM appointment WHERE id = :id").param("id", appointmentId)
				.query((rs, n) -> new AppointmentState(AppointmentStatus.valueOf(rs.getString("status")),
						instant(rs, "starts_at")))
				.optional();
	}

	public boolean responseMessageExists(String responseMessageId) {
		return jdbc.sql("SELECT count(*) FROM appointment_confirmation WHERE response_message_id = :r")
				.param("r", responseMessageId).query(Long.class).single() > 0;
	}

	/**
	 * Records the patient's answer. Succeeds (1) only while the request is still PENDIENTE and not past {@code limit}: two
	 * concurrent answers, a repeated one and a late one all get 0 and change nothing.
	 */
	public int answer(UUID id, ConfirmationStatus answer, String responseMessageId, Instant now, Instant limit) {
		return jdbc.sql("""
				UPDATE appointment_confirmation SET status = :status, responded_at = :now, response_message_id = :rid,
				       status_reason = NULL, updated_at = :now
				WHERE id = :id AND status = 'PENDIENTE' AND :now <= :limit""")
				.param("status", answer.name()).param("now", utc(now)).param("rid", responseMessageId)
				.param("id", id).param("limit", utc(limit)).update();
	}

	public int expire(UUID id, String reason, Instant now) {
		return jdbc.sql("""
				UPDATE appointment_confirmation SET status = 'VENCIDA', status_reason = :reason, updated_at = :now
				WHERE id = :id AND status = 'PENDIENTE'""")
				.param("id", id).param("reason", reason).param("now", utc(now)).update();
	}

	/** Marks every open request whose deadline passed; returns what changed so each one can be audited. */
	public List<AppointmentConfirmation> expireDue(Instant now) {
		return jdbc.sql("""
				UPDATE appointment_confirmation SET status = 'VENCIDA', status_reason = 'SIN_RESPUESTA', updated_at = :now
				WHERE status = 'PENDIENTE' AND expires_at < :now""" + " RETURNING " + COLUMNS)
				.param("now", utc(now)).query(ConfirmationRepository::map).list();
	}

	public void lock(UUID id) {
		jdbc.sql("SELECT id FROM appointment_confirmation WHERE id = :id FOR UPDATE").param("id", id).query(UUID.class).optional();
	}

	public int markNoContact(UUID id, String reason, Instant now) {
		return jdbc.sql("""
				UPDATE appointment_confirmation SET status = 'SIN_CONTACTO', status_reason = :reason, updated_at = :now
				WHERE id = :id AND status = 'PENDIENTE'""")
				.param("id", id).param("reason", reason).param("now", utc(now)).update();
	}

	/** A message that had failed was retried by hand: the request is open again unless it expired or another one is open. */
	public int reopen(UUID id, Instant now) {
		return jdbc.sql("""
				UPDATE appointment_confirmation c SET status = 'PENDIENTE', status_reason = NULL, updated_at = :now
				WHERE c.id = :id AND c.status = 'SIN_CONTACTO' AND c.expires_at >= :now
				  AND NOT EXISTS (SELECT 1 FROM appointment_confirmation o
				                  WHERE o.appointment_id = c.appointment_id AND o.status = 'PENDIENTE')""")
				.param("id", id).param("now", utc(now)).update();
	}

	// ---- candidates for the scheduler -------------------------------------------------------------

	/** Future appointments still to be confirmed whose first reminder is due and that never had a request for this slot. */
	public List<Candidate> dueFirstReminders(Instant now, int leadMinutes, int limit) {
		return jdbc.sql("""
				SELECT a.id, a.patient_id, a.starts_at FROM appointment a
				WHERE a.status IN ('PROGRAMADA', 'PENDIENTE_CONFIRMACION')
				  AND a.starts_at > :now AND a.starts_at <= :now + make_interval(mins => :lead)
				  AND NOT EXISTS (SELECT 1 FROM appointment_confirmation c
				                  WHERE c.appointment_id = a.id AND c.appointment_starts_at = a.starts_at)
				ORDER BY a.starts_at LIMIT :limit""")
				.param("now", utc(now)).param("lead", leadMinutes).param("limit", limit)
				.query((rs, n) -> new Candidate(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), instant(rs, 3))).list();
	}

	/** Open requests whose additional reminder is due and was not queued yet. */
	public List<Candidate> dueFollowups(Instant now, int followupLeadMinutes, int limit) {
		return jdbc.sql("""
				SELECT a.id, a.patient_id, a.starts_at FROM appointment_confirmation c
				JOIN appointment a ON a.id = c.appointment_id
				WHERE c.status = 'PENDIENTE' AND a.status IN ('PROGRAMADA', 'PENDIENTE_CONFIRMACION')
				  AND a.starts_at = c.appointment_starts_at
				  AND a.starts_at > :now AND a.starts_at <= :now + make_interval(mins => :lead)
				  AND NOT EXISTS (SELECT 1 FROM message_outbox o
				                  WHERE o.confirmation_id = c.id AND o.dedupe_key LIKE 'REMINDER\\_FOLLOWUP:%')
				ORDER BY a.starts_at LIMIT :limit""")
				.param("now", utc(now)).param("lead", followupLeadMinutes).param("limit", limit)
				.query((rs, n) -> new Candidate(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), instant(rs, 3))).list();
	}

	// ---- agenda view ------------------------------------------------------------------------------

	/** The latest request of each appointment with the delivery state of its last message. */
	public Map<UUID, ConfirmationSummary> summariesOf(Collection<UUID> appointmentIds, Instant now) {
		if (appointmentIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, ConfirmationSummary> result = new HashMap<>();
		jdbc.sql("""
				SELECT DISTINCT ON (c.appointment_id) c.appointment_id, c.id, c.status, c.status_reason, c.requested_at,
				       c.expires_at, c.responded_at, m.cnt, m.status AS m_status, m.blocked_reason, m.error_code,
				       m.created_at AS m_at, m.sent_at, m.delivered_at, m.read_at
				FROM appointment_confirmation c
				LEFT JOIN LATERAL (
				    SELECT o.status, o.blocked_reason, o.error_code, o.created_at, o.sent_at, o.delivered_at, o.read_at,
				           (SELECT count(*) FROM message_outbox x WHERE x.confirmation_id = c.id) AS cnt
				    FROM message_outbox o WHERE o.confirmation_id = c.id ORDER BY o.seq DESC LIMIT 1) m ON true
				WHERE c.appointment_id IN (:ids)
				ORDER BY c.appointment_id, c.requested_at DESC, c.id""")
				.param("ids", appointmentIds)
				.query((rs, n) -> {
					ConfirmationStatus status = ConfirmationStatus.valueOf(rs.getString("status"));
					Instant expires = instant(rs, "expires_at");
					long count = rs.getLong("cnt");
					return Map.entry(rs.getObject("appointment_id", UUID.class),
							new ConfirmationSummary(rs.getObject("id", UUID.class), status, rs.getString("status_reason"),
									instant(rs, "requested_at"), expires, instant(rs, "responded_at"),
									status == ConfirmationStatus.PENDIENTE && expires.isBefore(now), (int) count,
									rs.getString("m_status"), rs.getString("blocked_reason"), rs.getString("error_code"),
									instant(rs, "m_at"), instant(rs, "sent_at"), instant(rs, "delivered_at"),
									instant(rs, "read_at")));
				}).list().forEach(e -> result.put(e.getKey(), e.getValue()));
		return result;
	}

	// ---- mapping ----------------------------------------------------------------------------------

	private static AppointmentConfirmation map(ResultSet rs, int n) throws SQLException {
		return new AppointmentConfirmation(rs.getObject("id", UUID.class), rs.getObject("appointment_id", UUID.class),
				rs.getObject("patient_id", UUID.class), instant(rs, "appointment_starts_at"), rs.getString("token"),
				ConfirmationStatus.valueOf(rs.getString("status")), rs.getString("status_reason"),
				instant(rs, "requested_at"), instant(rs, "expires_at"), instant(rs, "responded_at"),
				rs.getString("response_message_id"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private static Instant instant(ResultSet rs, int index) throws SQLException {
		OffsetDateTime value = rs.getObject(index, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
