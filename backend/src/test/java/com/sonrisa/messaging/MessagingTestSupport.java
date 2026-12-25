package com.sonrisa.messaging;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.messaging.application.OutboxDispatcher;
import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

/**
 * Shared helpers. The messaging settings are one global row and the test schema is shared by every test class, so each test
 * starts from the documented defaults (everything off, SIMULATED provider) and cancels leftovers from earlier tests.
 */
abstract class MessagingTestSupport extends AbstractIntegrationTest {

	private static final AtomicInteger SLOTS = new AtomicInteger();
	private static final Instant FUTURE_BASE = Instant.parse("2041-01-01T00:00:00Z");

	@Autowired
	protected JsonMapper json;
	@Autowired
	protected OutboxDispatcher dispatcher;

	@BeforeEach
	@AfterEach
	void resetMessaging() {
		jdbc.sql("""
				UPDATE messaging_setting SET notifications_enabled = false, notify_on_create = false, notify_on_cancel = false,
				       notify_on_reschedule = false, reminders_enabled = false, reminder_lead_minutes = NULL,
				       send_window_start = NULL, send_window_end = NULL, simulation_outcome = 'DELIVER',
				       reminder_followup_lead_minutes = NULL, confirmation_window_minutes = NULL, no_response_action = 'MARK_EXPIRED'""").update();
		jdbc.sql("UPDATE whatsapp_connection SET provider = 'SIMULATED', status = 'SIMULATED'").update();
		jdbc.sql("UPDATE message_outbox SET status = 'CANCELLED' WHERE status IN ('PENDING', 'SENDING')").update();
	}

	protected static Instant futureSlot() {
		return FUTURE_BASE.plus(Duration.ofHours(3L * SLOTS.incrementAndGet()));
	}

	protected void enable(String outcome) {
		jdbc.sql("""
				UPDATE messaging_setting SET notifications_enabled = true, notify_on_create = true, notify_on_cancel = true,
				       notify_on_reschedule = true, simulation_outcome = :o""").param("o", outcome).update();
	}

	protected JsonNode body(ResultActions result) throws Exception {
		return json.readTree(result.andReturn().getResponse().getContentAsString());
	}

	protected ApiClient admin() throws Exception {
		return loggedIn(createUser("ADMIN"));
	}

	protected ApiClient assistant() throws Exception {
		return loggedIn(createUser("ASSISTANT"));
	}

	/** Synthetic patient with a Colombian mobile phone; returns its id. */
	protected String createPatient(ApiClient assistant, String firstName, String phone) throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("documentType", "CC");
		body.put("documentNumber", String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L)));
		body.put("firstName", firstName);
		body.put("lastName", "Prueba");
		body.put("birthDate", "1990-05-10");
		if (phone != null) {
			body.put("phone", phone);
		}
		else {
			body.put("email", "sin-telefono-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test");
		}
		return body(assistant.post("/api/patients", json.writeValueAsString(body)).andExpect(status().isCreated()))
				.get("id").asString();
	}

	protected String optedInPatient(ApiClient assistant) throws Exception {
		String patient = createPatient(assistant, "Paciente", "300 000 0000");
		optIn(assistant, patient);
		return patient;
	}

	protected void optIn(ApiClient assistant, String patientId) throws Exception {
		preference(assistant, patientId, "OPT_IN");
	}

	protected void preference(ApiClient assistant, String patientId, String decision) throws Exception {
		assistant.post("/api/patients/" + patientId + "/communication-preferences",
				"{\"channel\":\"WHATSAPP\",\"status\":\"" + decision + "\",\"source\":\"IN_PERSON\"}")
				.andExpect(status().isCreated());
	}

	protected String createAppointment(ApiClient client, String patientId, Instant startsAt) throws Exception {
		String body = "{\"patientId\":\"" + patientId + "\",\"reason\":\"Control de prueba\",\"startsAt\":\"" + startsAt
				+ "\",\"durationMinutes\":30}";
		return body(client.post("/api/appointments", body).andExpect(status().isCreated())).get("id").asString();
	}

	/** Makes the database refuse some rows while {@code action} runs: the failure a broken messaging module would cause. */
	protected void whileRefusing(String table, String check, Action action) throws Exception {
		jdbc.sql("ALTER TABLE " + table + " ADD CONSTRAINT test_forced_failure CHECK (" + check + ") NOT VALID").update();
		try {
			action.run();
		}
		finally {
			jdbc.sql("ALTER TABLE " + table + " DROP CONSTRAINT test_forced_failure").update();
		}
	}

	protected interface Action {
		void run() throws Exception;
	}

	/** The reschedule rule needs a confirmed (or pending-confirmation) appointment. */
	protected void confirm(String appointmentId) {
		jdbc.sql("UPDATE appointment SET status = 'CONFIRMADA' WHERE id = :id").param("id", UUID.fromString(appointmentId)).update();
	}

	protected long outboxCount(String appointmentId) {
		return jdbc.sql("SELECT count(*) FROM message_outbox WHERE appointment_id = :a")
				.param("a", UUID.fromString(appointmentId)).query(Long.class).single();
	}

	protected JsonNode messagesOf(ApiClient admin, String appointmentId) throws Exception {
		return body(admin.get("/api/messaging/messages?appointmentId=" + appointmentId).andExpect(status().isOk()));
	}

	/** The single message of an appointment (fails the test if there are none or several). */
	protected JsonNode onlyMessage(ApiClient admin, String appointmentId) throws Exception {
		JsonNode all = messagesOf(admin, appointmentId);
		org.assertj.core.api.Assertions.assertThat(all.size()).isEqualTo(1);
		return all.get(0);
	}
}
