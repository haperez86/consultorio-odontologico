package com.sonrisa.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

import com.sonrisa.support.ApiClient;

/** Create, read, update, overlaps and state transitions. */
class AppointmentApiTest extends AgendaTestSupport {

	private static String range(Instant from, Instant to) {
		return "/api/appointments?from=" + from + "&to=" + to;
	}

	// ---- create -----------------------------------------------------------------------------------

	@Test
	void createReturns201WithPatientServiceReminderAndFirstEvent() throws Exception {
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String patient = createPatient(assistant, "Ana");
		String service = body(admin.post("/api/services",
				"{\"name\":\"Servicio " + unique() + "\",\"suggestedDurationMinutes\":45}")).get("id").asString();
		Instant start = futureSlot();
		JsonNode created = body(assistant.post("/api/appointments",
				appointmentBody(patient, start, null, "serviceId", service, "reason", null,
						"adminNotes", "Llamar antes de llegar"))
				.andExpect(status().isCreated()));
		assertThat(created.get("status").asString()).isEqualTo("PROGRAMADA");
		assertThat(created.get("durationMinutes").asInt()).isEqualTo(45);
		assertThat(Instant.parse(created.get("endsAt").asString())).isEqualTo(start.plus(Duration.ofMinutes(45)));
		assertThat(created.get("patient").get("firstName").asString()).isEqualTo("Ana");
		assertThat(created.get("service").get("id").asString()).isEqualTo(service);
		assertThat(created.get("adminNotes").asString()).isEqualTo("Llamar antes de llegar");
		assertThat(created.get("reminder").get("status").asString()).isEqualTo("SCHEDULED");
		assertThat(Instant.parse(created.get("reminder").get("scheduledFor").asString()))
				.isEqualTo(start.minus(Duration.ofHours(24)));
		assertThat(created.get("events")).hasSize(1);
		assertThat(created.get("events").get(0).get("eventType").asString()).isEqualTo("CREATED");
		assertThat(created.get("events").get(0).get("actorName").asString()).isEqualTo("Usuario de prueba");
	}

	@Test
	void anAppointmentThatAlreadyStartedIsNotBookedNorMovedToThePast() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		Instant past = Instant.now().minus(Duration.ofDays(1));

		assistant.post("/api/appointments", appointmentBody(patient, past, 30)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("No se pueden agendar citas en una fecha u hora que ya pasó."));
		String id = createAppointment(assistant, patient, futureSlot());
		forceStatus(id, "CONFIRMADA");
		assistant.post("/api/appointments/" + id + "/reschedule", "{\"startsAt\":\"" + past + "\",\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isBadRequest());

		assertThat(statusOf(id)).isEqualTo("CONFIRMADA");
	}

	/** Reception books the patient who just walked in, a couple of minutes after the chosen time. */
	@Test
	void anAppointmentStartingMomentsAgoIsStillBooked() throws Exception {
		ApiClient assistant = assistant();
		assistant.post("/api/appointments",
				appointmentBody(createPatient(assistant), Instant.now().minus(Duration.ofMinutes(3)), 5))
				.andExpect(status().isCreated());
	}

	@Test
	void reminderOfAnAppointmentWithinTheLeadIsDueNow() throws Exception {
		ApiClient assistant = assistant();
		JsonNode created = body(assistant.post("/api/appointments",
				appointmentBody(createPatient(assistant), Instant.now().plus(Duration.ofHours(23)), 30)).andExpect(status().isCreated()));
		Instant scheduledFor = Instant.parse(created.get("reminder").get("scheduledFor").asString());
		assertThat(scheduledFor).isBetween(Instant.now().minusSeconds(60), Instant.now().plusSeconds(5));
	}

	@Test
	void durationComesFromTheBodyThenTheServiceOtherwise400() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		// Seeded services have no duration: neither body nor service gives one.
		String seeded = "0d6f1c1e-6a0b-4d6e-9d0a-000000000003";
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), null, "serviceId", seeded))
				.andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), null))
				.andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 4)).andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 481))
				.andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 20, "serviceId", seeded))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.durationMinutes").value(20));
	}

	@Test
	void createValidationAndNotFound() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		assistant.post("/api/appointments", "{}").andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 30, "startsAt", null))
				.andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 30, "patientId", null))
				.andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 30, "startsAt", "mañana"))
				.andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 30, "reason", null))
				.andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 30, "reason", "x".repeat(201)))
				.andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 30, "adminNotes", "x".repeat(501)))
				.andExpect(status().isBadRequest());
		assistant.post("/api/appointments", appointmentBody(UUID.randomUUID().toString(), futureSlot(), 30))
				.andExpect(status().isNotFound());
		assistant.post("/api/appointments",
				appointmentBody(patient, futureSlot(), 30, "serviceId", UUID.randomUUID().toString()))
				.andExpect(status().isNotFound());
	}

	@Test
	void inactivePatientOrServiceIs409() throws Exception {
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String patient = createPatient(assistant);
		admin.post("/api/patients/" + patient + "/deactivate", "{\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isOk());
		assistant.post("/api/appointments", appointmentBody(patient, futureSlot(), 30))
				.andExpect(status().isConflict());

		String service = body(admin.post("/api/services", "{\"name\":\"Servicio " + unique() + "\"}")).get("id")
				.asString();
		admin.post("/api/services/" + service + "/deactivate", null).andExpect(status().isOk());
		assistant.post("/api/appointments",
				appointmentBody(createPatient(assistant), futureSlot(), 30, "serviceId", service))
				.andExpect(status().isConflict());
	}

	// ---- overlaps ---------------------------------------------------------------------------------

	@Test
	void overlappingSlotsAre409AndContiguousSlotsAreAccepted() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		Instant a = futureSlot();
		Instant b = a.plus(Duration.ofMinutes(30));
		Instant c = b.plus(Duration.ofMinutes(30));
		createAppointment(assistant, patient, a);
		// [a,b) and [b,c) do not cross.
		createAppointment(assistant, patient, b);
		for (Instant start : new Instant[] { a, a.minus(Duration.ofMinutes(10)), a.plus(Duration.ofMinutes(10)),
				b.plus(Duration.ofMinutes(20)) }) {
			assistant.post("/api/appointments", appointmentBody(patient, start, 30))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value("La franja seleccionada ya está ocupada por otra cita."));
		}
		// Containing both, and contained in the first.
		assistant.post("/api/appointments", appointmentBody(patient, a.minus(Duration.ofMinutes(15)), 90))
				.andExpect(status().isConflict());
		assistant.post("/api/appointments", appointmentBody(patient, a.plus(Duration.ofMinutes(5)), 5))
				.andExpect(status().isConflict());
		// Right after the second one the agenda is free again.
		assistant.post("/api/appointments", appointmentBody(patient, c, 30)).andExpect(status().isCreated());
	}

	@Test
	void cancelledAppointmentsDoNotBlockTheSlot() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		Instant start = futureSlot();
		String id = createAppointment(assistant, patient, start);
		assistant.post("/api/appointments", appointmentBody(patient, start, 30)).andExpect(status().isConflict());
		assistant.post("/api/appointments/" + id + "/transition",
				"{\"to\":\"CANCELADA\",\"reason\":\"Motivo de prueba\"}").andExpect(status().isOk());
		assistant.post("/api/appointments", appointmentBody(patient, start, 30)).andExpect(status().isCreated());
	}

	@Test
	void theDatabaseGuaranteesNoOverlapWithBuiltInRangesOnly() {
		assertThat(jdbc.sql("SELECT count(*) FROM pg_extension WHERE extname = 'btree_gist'").query(Long.class)
				.single()).isZero();
		assertThat(jdbc.sql("""
				SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'appointment_no_overlap'
						AND connamespace = current_schema()::regnamespace""")
				.query(String.class).single()).contains("EXCLUDE USING gist").contains("tstzrange");
	}

	// ---- read -------------------------------------------------------------------------------------

	@Test
	void listFiltersByStatusAndPatientAndIsOrdered() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		String other = createPatient(assistant);
		Instant second = futureSlot();
		Instant first = second.minus(Duration.ofHours(1));
		String laterId = createAppointment(assistant, patient, second);
		String earlierId = createAppointment(assistant, patient, first);
		createAppointment(assistant, other, second.plus(Duration.ofHours(1)));
		forceStatus(laterId, "CONFIRMADA");
		String window = range(first.minusSeconds(60), second.plus(Duration.ofHours(2)));
		assistant.get(window + "&patientId=" + patient).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].id").value(earlierId))
				.andExpect(jsonPath("$[1].id").value(laterId));
		assistant.get(window + "&patientId=" + patient + "&status=CONFIRMADA")
				.andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(laterId));
		assistant.get(window + "&status=NOPE").andExpect(status().isBadRequest());
	}

	@Test
	void rangeValidation() throws Exception {
		ApiClient assistant = assistant();
		Instant from = Instant.parse("2041-01-01T00:00:00Z");
		assistant.get("/api/appointments").andExpect(status().isBadRequest());
		assistant.get("/api/appointments?from=" + from).andExpect(status().isBadRequest());
		assistant.get(range(from, from)).andExpect(status().isBadRequest());
		assistant.get(range(from, from.minusSeconds(1))).andExpect(status().isBadRequest());
		assistant.get("/api/appointments?from=ayer&to=hoy").andExpect(status().isBadRequest());
		assistant.get(range(from, from.plus(Duration.ofDays(62)))).andExpect(status().isOk());
		assistant.get(range(from, from.plus(Duration.ofDays(62)).plusSeconds(1))).andExpect(status().isBadRequest());
	}

	@Test
	void getDetailAnd404() throws Exception {
		ApiClient assistant = assistant();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		assistant.get("/api/appointments/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
				.andExpect(jsonPath("$.events.length()").value(1));
		assistant.get("/api/appointments/" + UUID.randomUUID()).andExpect(status().isNotFound());
		assistant.get("/api/appointments/no-es-un-uuid").andExpect(status().isBadRequest());
	}

	// ---- update -----------------------------------------------------------------------------------

	@Test
	void updateChangesDetailsOnlyInEditableStatesAndKeepsTheSchedule() throws Exception {
		ApiClient assistant = assistant();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		JsonNode before = body(assistant.get("/api/appointments/" + id));
		JsonNode updated = body(assistant.put("/api/appointments/" + id,
				"{\"reason\":\"Otro motivo\",\"adminNotes\":\"Nota nueva\"}").andExpect(status().isOk()));
		assertThat(updated.get("reason").asString()).isEqualTo("Otro motivo");
		assertThat(updated.get("adminNotes").asString()).isEqualTo("Nota nueva");
		assertThat(updated.get("startsAt")).isEqualTo(before.get("startsAt"));
		assertThat(updated.get("events")).hasSize(2);
		assistant.put("/api/appointments/" + id, "{}").andExpect(status().isBadRequest());
		assistant.put("/api/appointments/" + id, "{\"reason\":\"" + "x".repeat(201) + "\"}")
				.andExpect(status().isBadRequest());
		assistant.put("/api/appointments/" + id, "{\"serviceId\":\"" + UUID.randomUUID() + "\"}")
				.andExpect(status().isNotFound());
		assistant.put("/api/appointments/" + UUID.randomUUID(), "{\"reason\":\"x\"}").andExpect(status().isNotFound());
		for (String other : new String[] { "EN_RECEPCION", "EN_ATENCION", "COMPLETADA", "CANCELADA", "REPROGRAMADA",
				"NO_ASISTIO" }) {
			forceStatus(id, other);
			assistant.put("/api/appointments/" + id, "{\"reason\":\"No debe cambiar\"}")
					.andExpect(status().isConflict());
		}
		forceStatus(id, "CONFIRMADA");
		assistant.put("/api/appointments/" + id, "{\"reason\":\"Aun editable\"}").andExpect(status().isOk());
	}

	// ---- transitions ------------------------------------------------------------------------------

	@Test
	void everyPairOfStatesBehavesAsTheSpecificationSays() throws Exception {
		ApiClient assistant = assistant();
		ApiClient dentist = dentist();
		String patient = createPatient(assistant);
		Map<String, Set<String>> valid = Map.of(
				"PROGRAMADA", Set.of("PENDIENTE_CONFIRMACION", "CANCELADA"),
				"PENDIENTE_CONFIRMACION", Set.of("CONFIRMADA", "CANCELADA"),
				"CONFIRMADA", Set.of("EN_RECEPCION", "CANCELADA", "NO_ASISTIO"),
				"EN_RECEPCION", Set.of("EN_ATENCION", "CANCELADA"),
				"EN_ATENCION", Set.of("COMPLETADA"));
		String[] all = { "PROGRAMADA", "PENDIENTE_CONFIRMACION", "CONFIRMADA", "EN_RECEPCION", "EN_ATENCION",
				"COMPLETADA", "CANCELADA", "REPROGRAMADA", "NO_ASISTIO" };
		for (String from : all) {
			for (String to : all) {
				String id = createAppointment(assistant, patient, futureSlot());
				forceStatus(id, from);
				ApiClient actor = to.equals("EN_ATENCION") || to.equals("COMPLETADA") ? dentist : assistant;
				String request = "{\"to\":\"" + to + "\",\"reason\":\"Motivo de prueba\"}";
				boolean allowed = valid.getOrDefault(from, Set.of()).contains(to);
				actor.post("/api/appointments/" + id + "/transition", request)
						.andExpect(status().is(allowed ? 200 : 409));
				assertThat(statusOf(id)).as(from + " -> " + to).isEqualTo(allowed ? to : from);
			}
		}
	}

	@Test
	void transitionStampsTimesAndCancelRequiresAReason() throws Exception {
		ApiClient assistant = assistant();
		ApiClient dentist = dentist();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		String url = "/api/appointments/" + id + "/transition";
		assistant.post(url, "{\"to\":\"PENDIENTE_CONFIRMACION\"}").andExpect(status().isOk());
		assistant.post(url, "{\"to\":\"CONFIRMADA\"}").andExpect(status().isOk());
		assistant.post(url, "{\"to\":\"EN_RECEPCION\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.checkedInAt").isNotEmpty());
		dentist.post(url, "{\"to\":\"EN_ATENCION\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.startedAt").isNotEmpty());
		dentist.post(url, "{\"to\":\"COMPLETADA\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.completedAt").isNotEmpty());
		JsonNode detail = body(assistant.get("/api/appointments/" + id));
		assertThat(detail.get("events")).hasSize(6);
		assertThat(detail.get("events").get(5).get("fromStatus").asString()).isEqualTo("EN_ATENCION");
		assertThat(detail.get("events").get(5).get("toStatus").asString()).isEqualTo("COMPLETADA");

		String other = createAppointment(assistant, createPatient(assistant), futureSlot());
		String otherUrl = "/api/appointments/" + other + "/transition";
		assistant.post(otherUrl, "{\"to\":\"CANCELADA\"}").andExpect(status().isBadRequest());
		assistant.post(otherUrl, "{\"to\":\"CANCELADA\",\"reason\":\"tres\"}").andExpect(status().isBadRequest());
		assistant.post(otherUrl, "{\"to\":\"CANCELADA\",\"reason\":\"Paciente avisa\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.cancelledAt").isNotEmpty())
				.andExpect(jsonPath("$.cancellationReason").value("Paciente avisa"));
	}

	@Test
	void transitionValidationAnd404() throws Exception {
		ApiClient assistant = assistant();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		String url = "/api/appointments/" + id + "/transition";
		assistant.post(url, "{}").andExpect(status().isBadRequest());
		assistant.post(url, "{\"to\":\"INVENTADO\"}").andExpect(status().isBadRequest());
		assistant.post(url, "{\"to\":\"CANCELADA\",\"reason\":\"" + "x".repeat(301) + "\"}")
				.andExpect(status().isBadRequest());
		assistant.post(url, "{\"to\":\"REPROGRAMADA\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Transición de estado no permitida."));
		assistant.post("/api/appointments/" + UUID.randomUUID() + "/transition",
				"{\"to\":\"CANCELADA\",\"reason\":\"Motivo de prueba\"}").andExpect(status().isNotFound());
		assertThat(statusOf(id)).isEqualTo("PROGRAMADA");
	}

	@Test
	void cancellingCancelsTheReminderAndAFinalAppointmentIsNotReopened() throws Exception {
		ApiClient assistant = assistant();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		assistant.post("/api/appointments/" + id + "/transition",
				"{\"to\":\"CANCELADA\",\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.reminder.status").value("CANCELLED"));
		assertThat(count("SELECT count(*) FROM appointment_reminder WHERE appointment_id = :p1 AND status = 'CANCELLED'",
				UUID.fromString(id))).isEqualTo(1);
		assistant.post("/api/appointments/" + id + "/transition", "{\"to\":\"PROGRAMADA\"}")
				.andExpect(status().isConflict());
		assistant.post("/api/appointments/" + id + "/reminder/simulate", null).andExpect(status().isConflict());
	}
}
