package com.sonrisa.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import tools.jackson.databind.JsonNode;

import com.sonrisa.support.ApiClient;

/** Atomic reschedule (RF-013) and the one-reminder-per-appointment guarantee. */
class RescheduleIntegrationTest extends AgendaTestSupport {

	private String confirmed(ApiClient assistant, String patient, Instant start) throws Exception {
		String id = createAppointment(assistant, patient, start);
		assistant.post("/api/appointments/" + id + "/transition", "{\"to\":\"PENDIENTE_CONFIRMACION\"}")
				.andExpect(status().isOk());
		assistant.post("/api/appointments/" + id + "/transition", "{\"to\":\"CONFIRMADA\"}")
				.andExpect(status().isOk());
		return id;
	}

	private static String reschedule(Instant to, String reason) {
		return "{\"startsAt\":\"" + to + "\",\"reason\":\"" + reason + "\"}";
	}

	private long events(String id) {
		return count("SELECT count(*) FROM appointment_event WHERE appointment_id = :p1", UUID.fromString(id));
	}

	@Test
	void rescheduleIsAtomicWithHistoryInBothAppointmentsAndReminderSwap() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		Instant oldStart = futureSlot();
		Instant newStart = futureSlot();
		String oldId = confirmed(assistant, patient, oldStart);

		JsonNode created = body(assistant.post("/api/appointments/" + oldId + "/reschedule",
				reschedule(newStart, "Pedido del paciente")).andExpect(status().isOk()));
		String newId = created.get("id").asString();
		assertThat(newId).isNotEqualTo(oldId);
		assertThat(created.get("status").asString()).isEqualTo("PROGRAMADA");
		assertThat(created.get("rescheduledFromId").asString()).isEqualTo(oldId);
		assertThat(Instant.parse(created.get("startsAt").asString())).isEqualTo(newStart);
		assertThat(created.get("durationMinutes").asInt()).isEqualTo(30);
		assertThat(created.get("patient").get("id").asString()).isEqualTo(patient);
		assertThat(created.get("reminder").get("status").asString()).isEqualTo("SCHEDULED");

		JsonNode old = body(assistant.get("/api/appointments/" + oldId));
		assertThat(old.get("status").asString()).isEqualTo("REPROGRAMADA");
		assertThat(old.get("rescheduledToId").asString()).isEqualTo(newId);
		assertThat(old.get("reminder").get("status").asString()).isEqualTo("CANCELLED");
		JsonNode oldEvent = old.get("events").get(old.get("events").size() - 1);
		assertThat(oldEvent.get("eventType").asString()).isEqualTo("RESCHEDULED");
		assertThat(oldEvent.get("fromStatus").asString()).isEqualTo("CONFIRMADA");
		assertThat(oldEvent.get("toStatus").asString()).isEqualTo("REPROGRAMADA");
		assertThat(Instant.parse(oldEvent.get("fromStartsAt").asString())).isEqualTo(oldStart);
		assertThat(Instant.parse(oldEvent.get("toStartsAt").asString())).isEqualTo(newStart);
		assertThat(oldEvent.get("reason").asString()).isEqualTo("Pedido del paciente");
		assertThat(oldEvent.get("actorName").asString()).isNotBlank();

		JsonNode fresh = body(assistant.get("/api/appointments/" + newId));
		assertThat(fresh.get("events")).hasSize(1);
		assertThat(fresh.get("events").get(0).get("eventType").asString()).isEqualTo("RESCHEDULE_CREATED");
		assertThat(Instant.parse(fresh.get("events").get(0).get("fromStartsAt").asString())).isEqualTo(oldStart);
		// The old slot is free again, the new one is taken.
		assistant.post("/api/appointments", appointmentBody(patient, oldStart, 30)).andExpect(status().isCreated());
		assistant.post("/api/appointments", appointmentBody(patient, newStart, 30)).andExpect(status().isConflict());
		// Exactly one reminder in force per appointment.
		assertThat(count("SELECT count(*) FROM appointment_reminder WHERE appointment_id = :p1 AND status <> 'CANCELLED'",
				UUID.fromString(oldId))).isZero();
		assertThat(count("SELECT count(*) FROM appointment_reminder WHERE appointment_id = :p1 AND status <> 'CANCELLED'",
				UUID.fromString(newId))).isEqualTo(1);
	}

	@Test
	void aClashingNewSlotIs409AndChangesNothing() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		String id = confirmed(assistant, patient, futureSlot());
		Instant taken = futureSlot();
		createAppointment(assistant, patient, taken);
		long eventsBefore = events(id);
		long appointmentsBefore = count("SELECT count(*) FROM appointment WHERE patient_id = :p1",
				UUID.fromString(patient));
		long remindersBefore = count("SELECT count(*) FROM appointment_reminder");

		assistant.post("/api/appointments/" + id + "/reschedule",
				reschedule(taken.plus(Duration.ofMinutes(10)), "Pedido del paciente"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("La franja seleccionada ya está ocupada por otra cita."));

		assertThat(statusOf(id)).isEqualTo("CONFIRMADA");
		assertThat(events(id)).isEqualTo(eventsBefore);
		assertThat(count("SELECT count(*) FROM appointment WHERE patient_id = :p1", UUID.fromString(patient)))
				.isEqualTo(appointmentsBefore);
		assertThat(count("SELECT count(*) FROM appointment_reminder")).isEqualTo(remindersBefore);
		assertThat(count("SELECT count(*) FROM appointment_reminder WHERE appointment_id = :p1 AND status = 'SCHEDULED'",
				UUID.fromString(id))).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM appointment WHERE rescheduled_to_id IS NOT NULL AND id = :p1",
				UUID.fromString(id))).isZero();
	}

	@Test
	void theNewSlotMayOverlapTheAppointmentBeingMoved() throws Exception {
		ApiClient assistant = assistant();
		Instant start = futureSlot();
		String id = confirmed(assistant, createPatient(assistant), start);
		assistant.post("/api/appointments/" + id + "/reschedule",
				"{\"startsAt\":\"" + start.plus(Duration.ofMinutes(15)) + "\",\"durationMinutes\":45,"
						+ "\"reason\":\"Se corre un rato\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.durationMinutes").value(45));
	}

	@Test
	void rescheduleRulesAndValidation() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		String programada = createAppointment(assistant, patient, futureSlot());
		String url = "/api/appointments/" + programada + "/reschedule";
		// Only PENDIENTE_CONFIRMACION or CONFIRMADA may be rescheduled.
		assistant.post(url, reschedule(futureSlot(), "Pedido del paciente")).andExpect(status().isConflict());
		for (String other : new String[] { "PROGRAMADA", "EN_RECEPCION", "EN_ATENCION", "COMPLETADA", "CANCELADA",
				"REPROGRAMADA", "NO_ASISTIO" }) {
			forceStatus(programada, other);
			assistant.post(url, reschedule(futureSlot(), "Pedido del paciente")).andExpect(status().isConflict());
		}
		forceStatus(programada, "PENDIENTE_CONFIRMACION");
		assistant.post(url, "{}").andExpect(status().isBadRequest());
		assistant.post(url, "{\"startsAt\":\"" + futureSlot() + "\"}").andExpect(status().isBadRequest());
		assistant.post(url, reschedule(futureSlot(), "tres")).andExpect(status().isBadRequest());
		assistant.post(url, "{\"startsAt\":\"" + futureSlot() + "\",\"reason\":\"Pedido del paciente\","
				+ "\"durationMinutes\":3}").andExpect(status().isBadRequest());
		assistant.post("/api/appointments/" + UUID.randomUUID() + "/reschedule",
				reschedule(futureSlot(), "Pedido del paciente")).andExpect(status().isNotFound());
		assistant.post(url, reschedule(futureSlot(), "Pedido del paciente")).andExpect(status().isOk());
	}

	@Test
	void onlyOneReminderInForceIsAllowedPerAppointment() throws Exception {
		ApiClient assistant = assistant();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO appointment_reminder (id, appointment_id, status, scheduled_for)
				VALUES (:id, :a, 'SCHEDULED', now())""").param("id", UUID.randomUUID())
				.param("a", UUID.fromString(id)).update()).isInstanceOf(DataAccessException.class);
		// A cancelled one does not count.
		jdbc.sql("""
				INSERT INTO appointment_reminder (id, appointment_id, status, scheduled_for)
				VALUES (:id, :a, 'CANCELLED', now())""").param("id", UUID.randomUUID())
				.param("a", UUID.fromString(id)).update();
	}
}
