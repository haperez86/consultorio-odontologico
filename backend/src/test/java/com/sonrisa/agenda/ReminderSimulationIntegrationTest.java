package com.sonrisa.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import tools.jackson.databind.JsonNode;

import com.sonrisa.agenda.application.ReminderService;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.support.ApiClient;

/** Reminder simulation (RF-015, FL-02, CA-06): nothing is sent and a missing reply never confirms. */
class ReminderSimulationIntegrationTest extends AgendaTestSupport {

	@Autowired
	private ReminderService reminders;

	private static String simulateUrl(String id) {
		return "/api/appointments/" + id + "/reminder/simulate";
	}

	private JsonNode simulate(ApiClient client, String id, int expected) throws Exception {
		return body(client.post(simulateUrl(id), null).andExpect(status().is(expected)));
	}

	@Test
	void permittedReminderIsSimulatedAndMovesToPendingConfirmationWithoutHealthData() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant, "Camila");
		optIn(assistant, patient);
		String service = "0d6f1c1e-6a0b-4d6e-9d0a-000000000003"; // Resinas
		Instant start = Instant.parse("2040-03-05T15:00:00Z"); // 10:00 in Bogota
		String id = body(assistant.post("/api/appointments", appointmentBody(patient, start, 30, "serviceId", service,
				"reason", "Dolor de muela fuerte")).andExpect(status().isCreated())).get("id").asString();

		JsonNode result = simulate(assistant, id, 200);
		assertThat(result.get("status").asString()).isEqualTo("PENDIENTE_CONFIRMACION");
		JsonNode reminder = result.get("reminder");
		assertThat(reminder.get("status").asString()).isEqualTo("SENT_SIMULATED");
		assertThat(reminder.get("simulatedAt").asString()).isNotBlank();
		String preview = reminder.get("messagePreview").asString();
		assertThat(preview).contains("Camila").contains("5 de marzo de 2040").contains("10:00");
		assertThat(preview).doesNotContain("Resinas").doesNotContain("Dolor").doesNotContain("muela");
		assertThat(preview.toLowerCase()).doesNotContain("diagn").doesNotContain("tratamiento")
				.doesNotContain("resultado");
		JsonNode events = result.get("events");
		assertThat(events.get(events.size() - 1).get("eventType").asString()).isEqualTo("REMINDER_SIMULATED");
	}

	@Test
	void simulationNeverConfirmsAndOnlyRunsOnce() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		optIn(assistant, patient);
		String id = createAppointment(assistant, patient, futureSlot());
		simulate(assistant, id, 200);
		assertThat(statusOf(id)).isEqualTo("PENDIENTE_CONFIRMACION");
		// A second simulation finds no SCHEDULED reminder; the state is untouched (no silent confirmation).
		simulate(assistant, id, 409);
		assertThat(statusOf(id)).isEqualTo("PENDIENTE_CONFIRMACION");
		assertThat(count("""
				SELECT count(*) FROM appointment_event WHERE appointment_id = :p1 AND to_status = 'CONFIRMADA'""",
				UUID.fromString(id))).isZero();
	}

	@Test
	void pendingConfirmationAppointmentKeepsItsStateWhenSimulated() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		optIn(assistant, patient);
		String id = createAppointment(assistant, patient, futureSlot());
		forceStatus(id, "PENDIENTE_CONFIRMACION");
		JsonNode result = simulate(assistant, id, 200);
		assertThat(result.get("status").asString()).isEqualTo("PENDIENTE_CONFIRMACION");
		assertThat(result.get("reminder").get("status").asString()).isEqualTo("SENT_SIMULATED");
	}

	@Test
	void withoutOptInTheReminderIsBlockedAndTheStateDoesNotChange() throws Exception {
		ApiClient assistant = assistant();
		String id = createAppointment(assistant, createPatient(assistant), futureSlot());
		JsonNode result = simulate(assistant, id, 200);
		assertThat(result.get("status").asString()).isEqualTo("PROGRAMADA");
		assertThat(result.get("reminder").get("status").asString()).isEqualTo("BLOCKED");
		assertThat(result.get("reminder").get("blockedReason").asString()).isEqualTo("NO_OPT_IN");
		assertThat(result.get("reminder").get("messagePreview").isNull()).isTrue();
		assertThat(statusOf(id)).isEqualTo("PROGRAMADA");
	}

	@Test
	void optOutWithdrawnConsentMissingPhoneAndInactivePatientAreBlocked() throws Exception {
		ApiClient assistant = assistant();
		ApiClient admin = admin();

		String optedOut = createPatient(assistant);
		optIn(assistant, optedOut);
		assistant.post("/api/patients/" + optedOut + "/communication-preferences",
				"{\"channel\":\"WHATSAPP\",\"status\":\"OPT_OUT\",\"source\":\"PHONE\"}").andExpect(status().isCreated());
		assertThat(blockedReason(assistant, optedOut)).isEqualTo("NO_OPT_IN");

		String withdrawn = createPatient(assistant);
		optIn(assistant, withdrawn);
		assistant.post("/api/patients/" + withdrawn + "/privacy-consents",
				"{\"decision\":\"REVOKED\",\"policyVersion\":\"v-prueba\",\"channel\":\"IN_PERSON\","
						+ "\"givenBy\":\"PATIENT\"}").andExpect(status().isCreated());
		assertThat(blockedReason(assistant, withdrawn)).isEqualTo("CONSENT_WITHDRAWN");

		String noPhone = createPatient(assistant, "Sin", "phone", null, "email", "sin-telefono@example.test");
		optIn(assistant, noPhone);
		assertThat(blockedReason(assistant, noPhone)).isEqualTo("NO_PHONE");

		String inactive = createPatient(assistant);
		optIn(assistant, inactive);
		String id = createAppointment(assistant, inactive, futureSlot());
		admin.post("/api/patients/" + inactive + "/deactivate", "{\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isOk());
		JsonNode blocked = simulate(assistant, id, 200);
		assertThat(blocked.get("reminder").get("blockedReason").asString()).isEqualTo("INACTIVE");
		assertThat(blocked.get("status").asString()).isEqualTo("PROGRAMADA");
	}

	private String blockedReason(ApiClient assistant, String patient) throws Exception {
		String id = createAppointment(assistant, patient, futureSlot());
		JsonNode result = simulate(assistant, id, 200);
		assertThat(result.get("status").asString()).isEqualTo("PROGRAMADA");
		assertThat(result.get("reminder").get("status").asString()).isEqualTo("BLOCKED");
		return result.get("reminder").get("blockedReason").asString();
	}

	@Test
	void simulationOnlyAppliesToProgrammedOrPendingAppointmentsAndMissingOnesAre404() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		optIn(assistant, patient);
		for (String status : new String[] { "CONFIRMADA", "EN_RECEPCION", "EN_ATENCION", "COMPLETADA", "CANCELADA",
				"REPROGRAMADA", "NO_ASISTIO" }) {
			String id = createAppointment(assistant, patient, futureSlot());
			forceStatus(id, status);
			simulate(assistant, id, 409);
			assertThat(statusOf(id)).isEqualTo(status);
		}
		simulate(assistant, UUID.randomUUID().toString(), 404);
		assistant.post("/api/appointments/no-es-un-uuid/reminder/simulate", null).andExpect(status().isBadRequest());
	}

	@Test
	void simulationIsAuditedWithoutThePreviewOrNames() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient assistant = loggedIn(email);
		String patient = createPatient(assistant, "Zulema" + unique());
		optIn(assistant, patient);
		String id = createAppointment(assistant, patient, futureSlot());
		simulate(assistant, id, 200);
		assertThat(auditCount("REMINDER_SIMULATED", email)).isEqualTo(1);
		String details = jdbc.sql("""
				SELECT details::text FROM audit_event WHERE actor_email = :e AND event_type = 'REMINDER_SIMULATED'""")
				.param("e", email).query(String.class).single();
		assertThat(details).contains(id).contains("SENT_SIMULATED").doesNotContain("Zulema")
				.doesNotContain("recordamos");
	}

	@Test
	void dueRemindersAreSimulatedAsTheSystemWithoutAnActor() throws Exception {
		ApiClient assistant = assistant();
		String patient = createPatient(assistant);
		optIn(assistant, patient);
		String id = createAppointment(assistant, patient, futureSlot());
		String notDue = createAppointment(assistant, patient, futureSlot());
		jdbc.sql("UPDATE appointment_reminder SET scheduled_for = now() - interval '1 minute' WHERE appointment_id = :id")
				.param("id", UUID.fromString(id)).update();

		List<UUID> due = reminders.dueAppointmentIds(1000);
		assertThat(due).contains(UUID.fromString(id)).doesNotContain(UUID.fromString(notDue));
		reminders.simulateAsSystem(UUID.fromString(id));
		assertThat(statusOf(id)).isEqualTo("PENDIENTE_CONFIRMACION");
		assertThat(reminders.dueAppointmentIds(1000)).doesNotContain(UUID.fromString(id));
		JsonNode last = body(assistant.get("/api/appointments/" + id)).get("events");
		assertThat(last.get(last.size() - 1).get("eventType").asString()).isEqualTo("REMINDER_SIMULATED");
		assertThat(last.get(last.size() - 1).get("actorName").isNull()).isTrue();
		assertThatThrownBy(() -> reminders.simulateAsSystem(UUID.fromString(id)))
				.isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.CONFLICT));
	}

	@Test
	void theSimulationJobIsDisabledByDefault() {
		// ReminderSimulationJob is package-private in the application package: look it up by name.
		assertThat(jdbc.sql("SELECT 1").query(Integer.class).single()).isEqualTo(1);
		org.springframework.context.ApplicationContext ctx = context;
		assertThat(ctx.getBeanNamesForType(ReminderService.class)).isNotEmpty();
		assertThat(java.util.Arrays.stream(ctx.getBeanDefinitionNames())
				.filter(n -> n.toLowerCase().contains("remindersimulationjob"))).isEmpty();
	}

	@Autowired
	private org.springframework.context.ApplicationContext context;
}
