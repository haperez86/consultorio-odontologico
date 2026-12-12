package com.sonrisa.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;

import com.sonrisa.support.ApiClient;

/** Audit trail without personal data, append-only history and minimum grants. */
class AppointmentHistoryIntegrationTest extends AgendaTestSupport {

	@Autowired
	private Environment env;

	@Test
	void auditRecordsIdsAndStatesButNeverPersonalData() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient assistant = loggedIn(email);
		String secretName = "Nombre" + unique();
		String patient = createPatient(assistant, secretName);
		optIn(assistant, patient);
		String id = body(assistant.post("/api/appointments",
				appointmentBody(patient, futureSlot(), 30, "reason", "motivo-secreto", "adminNotes", "nota-secreta"))
				.andExpect(status().isCreated())).get("id").asString();
		assistant.put("/api/appointments/" + id, "{\"reason\":\"motivo-secreto-2\",\"adminNotes\":\"nota-secreta-2\"}")
				.andExpect(status().isOk());
		assistant.post("/api/appointments/" + id + "/transition", "{\"to\":\"PENDIENTE_CONFIRMACION\"}")
				.andExpect(status().isOk());
		assistant.post("/api/appointments/" + id + "/transition",
				"{\"to\":\"CONFIRMADA\",\"reason\":\"motivo-secreto-3\"}").andExpect(status().isOk());
		String newId = body(assistant.post("/api/appointments/" + id + "/reschedule",
				"{\"startsAt\":\"" + futureSlot() + "\",\"reason\":\"motivo-secreto-4\"}")
				.andExpect(status().isOk())).get("id").asString();
		assistant.post("/api/appointments/" + newId + "/reminder/simulate", null).andExpect(status().isOk());
		assistant.post("/api/appointments/" + newId + "/transition",
				"{\"to\":\"CANCELADA\",\"reason\":\"motivo-secreto-5\"}").andExpect(status().isOk());

		assertThat(auditCount("APPOINTMENT_CREATED", email)).isEqualTo(1);
		assertThat(auditCount("APPOINTMENT_UPDATED", email)).isEqualTo(1);
		assertThat(auditCount("APPOINTMENT_STATUS_CHANGED", email)).isEqualTo(2);
		assertThat(auditCount("APPOINTMENT_RESCHEDULED", email)).isEqualTo(1);
		assertThat(auditCount("REMINDER_SIMULATED", email)).isEqualTo(1);
		assertThat(auditCount("APPOINTMENT_CANCELLED", email)).isEqualTo(1);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE actor_email = :e")
				.param("e", email).query(String.class).single();
		assertThat(details).contains(id).contains(newId).contains(patient)
				.doesNotContain(secretName).doesNotContain("motivo-secreto").doesNotContain("nota-secreta")
				.doesNotContain("300 000 0000").doesNotContain("Prueba").doesNotContain("recordamos");
	}

	@Test
	void failedActionsLeaveNoAuditEntry() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient assistant = loggedIn(email);
		String patient = createPatient(assistant);
		Instant start = futureSlot();
		createAppointment(assistant, patient, start);
		long before = auditCount("APPOINTMENT_CREATED", email);
		assistant.post("/api/appointments", appointmentBody(patient, start, 30)).andExpect(status().isConflict());
		assertThat(auditCount("APPOINTMENT_CREATED", email)).isEqualTo(before);
	}

	@Test
	void appointmentEventsAreAppendOnly() throws Exception {
		ApiClient assistant = assistant();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		assertThatThrownBy(() -> jdbc.sql("UPDATE appointment_event SET reason = 'x'").update())
				.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM appointment_event").update())
				.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("TRUNCATE appointment_event").update())
				.isInstanceOf(DataAccessException.class);
		assertThat(count("SELECT count(*) FROM appointment_event WHERE appointment_id = :p1", UUID.fromString(id)))
				.isEqualTo(1);
	}

	@Test
	void appointmentsAreNeverDeletedAndPatientsCannotBeRemovedWhileReferenced() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		createAppointment(assistant, patient, futureSlot());
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM patient WHERE id = :id").param("id", UUID.fromString(patient))
				.update()).isInstanceOf(DataAccessException.class);
	}

	@Test
	void runtimeRoleHoldsOnlyTheMinimumGrantsWhenRolesAreSeparated() {
		String owner = env.getProperty("spring.flyway.user");
		String runtime = env.getProperty("spring.datasource.username");
		assumeTrue(owner != null && !owner.equals(runtime), "Roles are not separated");
		for (String table : new String[] { "appointment", "appointment_event", "appointment_reminder" }) {
			assertThat(hasPrivilege(table, "SELECT")).isTrue();
			assertThat(hasPrivilege(table, "INSERT")).isTrue();
			assertThat(hasPrivilege(table, "DELETE")).isFalse();
			assertThat(hasPrivilege(table, "TRUNCATE")).isFalse();
		}
		assertThat(hasPrivilege("appointment_event", "UPDATE")).isFalse();
		assertThat(hasPrivilege("appointment", "UPDATE")).isTrue();
		assertThat(hasPrivilege("appointment_reminder", "UPDATE")).isTrue();
	}

	private boolean hasPrivilege(String table, String privilege) {
		return jdbc.sql("SELECT has_table_privilege(current_user, :t, :p)").param("t", table).param("p", privilege)
				.query(Boolean.class).single();
	}
}
