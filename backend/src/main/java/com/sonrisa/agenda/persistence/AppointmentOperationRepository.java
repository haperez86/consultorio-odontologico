package com.sonrisa.agenda.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.agenda.domain.AppointmentOperation;
import com.sonrisa.agenda.domain.AppointmentStatus;

/** Operations are always read through their author: nobody sees or settles someone else's. */
@Repository
public class AppointmentOperationRepository {

	private static final String SELECT = """
			SELECT o.idempotency_key, o.patient_id, o.starts_at, o.request_hash, o.state, o.appointment_id, a.status
			FROM appointment_operation o LEFT JOIN appointment a ON a.id = o.appointment_id
			WHERE o.actor_id = :actor""";

	private final JdbcClient jdbc;

	AppointmentOperationRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Serializes everything done with one key until the current transaction ends. */
	public void lock(UUID actor, UUID key) {
		jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:k, 7))")
				.param("k", "appointment-operation:" + actor + ":" + key).query((rs, n) -> 1).list();
	}

	public Optional<AppointmentOperation> find(UUID actor, UUID key) {
		return jdbc.sql(SELECT + " AND o.idempotency_key = :key").param("actor", actor).param("key", key)
				.query(AppointmentOperationRepository::map).optional();
	}

	/** Registered or completed operations whose result their author has not acknowledged yet. */
	public List<AppointmentOperation> open(UUID actor) {
		return jdbc.sql(SELECT + """
				 AND o.acknowledged_at IS NULL AND o.state <> 'ABANDONED'
				ORDER BY (o.state = 'PENDING') DESC, o.created_at DESC LIMIT 50""").param("actor", actor)
				.query(AppointmentOperationRepository::map).list();
	}

	/** False when this user already has an unresolved operation for the patient. */
	public boolean insert(UUID actor, UUID key, UUID patientId, Instant startsAt, String requestHash) {
		return jdbc.sql("""
				INSERT INTO appointment_operation (actor_id, idempotency_key, patient_id, starts_at, request_hash)
				VALUES (:actor, :key, :patient, :startsAt, :hash)
				ON CONFLICT (actor_id, patient_id) WHERE state = 'PENDING' DO NOTHING""")
				.param("actor", actor).param("key", key).param("patient", patientId)
				.param("startsAt", OffsetDateTime.ofInstant(startsAt, ZoneOffset.UTC)).param("hash", requestHash)
				.update() == 1;
	}

	public void complete(UUID actor, UUID key, UUID appointmentId) {
		jdbc.sql("""
				UPDATE appointment_operation SET state = 'COMPLETED', appointment_id = :appointment, resolved_at = now()
				WHERE actor_id = :actor AND idempotency_key = :key AND state = 'PENDING'""")
				.param("appointment", appointmentId).param("actor", actor).param("key", key).update();
	}

	public void abandon(UUID actor, UUID key) {
		jdbc.sql("""
				UPDATE appointment_operation SET state = 'ABANDONED', resolved_at = now()
				WHERE actor_id = :actor AND idempotency_key = :key AND state = 'PENDING'""")
				.param("actor", actor).param("key", key).update();
	}

	public void acknowledge(UUID actor, UUID key) {
		jdbc.sql("""
				UPDATE appointment_operation SET acknowledged_at = now()
				WHERE actor_id = :actor AND idempotency_key = :key AND state <> 'PENDING' AND acknowledged_at IS NULL""")
				.param("actor", actor).param("key", key).update();
	}

	private static AppointmentOperation map(ResultSet rs, int row) throws SQLException {
		String status = rs.getString("status");
		return new AppointmentOperation(rs.getObject("idempotency_key", UUID.class),
				rs.getObject("patient_id", UUID.class), rs.getObject("starts_at", OffsetDateTime.class).toInstant(),
				rs.getString("request_hash"), AppointmentOperation.State.valueOf(rs.getString("state")),
				rs.getObject("appointment_id", UUID.class),
				status == null ? null : AppointmentStatus.valueOf(status));
	}
}
