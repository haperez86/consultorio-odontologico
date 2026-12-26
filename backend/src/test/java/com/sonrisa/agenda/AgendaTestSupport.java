package com.sonrisa.agenda;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

/**
 * Helpers for the agenda tests. The exclusion constraint is global to the clinic and the test schema is shared by
 * every test class, so each test takes its own time slots from a monotonic allocator.
 */
abstract class AgendaTestSupport extends AbstractIntegrationTest {

	private static final AtomicInteger SLOTS = new AtomicInteger();
	private static final Instant FUTURE_BASE = Instant.parse("2040-01-01T00:00:00Z");

	@Autowired
	protected JsonMapper json;

	/** A free slot start in 2040 (3 h apart, so slots up to 3 h long never touch). */
	protected static Instant futureSlot() {
		return FUTURE_BASE.plus(Duration.ofHours(3L * SLOTS.incrementAndGet()));
	}

	protected static String unique() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 10; i++) {
			sb.append((char) ('a' + ThreadLocalRandom.current().nextInt(26)));
		}
		return sb.toString();
	}

	protected ApiClient admin() throws Exception {
		return loggedIn(createUser("ADMIN"));
	}

	protected ApiClient assistant() throws Exception {
		return loggedIn(createUser("ASSISTANT"));
	}

	protected ApiClient dentist() throws Exception {
		return loggedIn(createUser("DENTIST"));
	}

	protected ApiClient nobody() throws Exception {
		return loggedIn(createUser());
	}

	protected JsonNode body(ResultActions result) throws Exception {
		return json.readTree(result.andReturn().getResponse().getContentAsString());
	}

	protected String toJson(Map<String, Object> map) {
		return json.writeValueAsString(map);
	}

	/** Creates a synthetic active patient with a phone; returns its id. {@code null} override values remove a key. */
	protected String createPatient(ApiClient assistant, String firstName, Object... overrides) throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("documentType", "CC");
		body.put("documentNumber", String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L)));
		body.put("firstName", firstName);
		body.put("lastName", "Prueba");
		body.put("birthDate", "1990-05-10");
		body.put("phone", "300 000 0000");
		for (int i = 0; i < overrides.length; i += 2) {
			if (overrides[i + 1] == null) {
				body.remove((String) overrides[i]);
			}
			else {
				body.put((String) overrides[i], overrides[i + 1]);
			}
		}
		return body(assistant.post("/api/patients", toJson(body)).andExpect(status().isCreated())).get("id")
				.asString();
	}

	protected String createPatient(ApiClient assistant) throws Exception {
		return createPatient(assistant, "Paciente");
	}

	protected void optIn(ApiClient assistant, String patientId) throws Exception {
		assistant.post("/api/patients/" + patientId + "/communication-preferences",
				"{\"channel\":\"WHATSAPP\",\"status\":\"OPT_IN\",\"source\":\"IN_PERSON\"}")
				.andExpect(status().isCreated());
	}

	/** Request body; pairs of (key, value) in {@code extra} override defaults and a {@code null} value removes the key. */
	protected String appointmentBody(String patientId, Instant startsAt, Integer minutes, Object... extra) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("patientId", patientId);
		body.put("reason", "Control de prueba");
		body.put("startsAt", startsAt.toString());
		if (minutes != null) {
			body.put("durationMinutes", minutes);
		}
		for (int i = 0; i < extra.length; i += 2) {
			if (extra[i + 1] == null) {
				body.remove((String) extra[i]);
			}
			else {
				body.put((String) extra[i], extra[i + 1]);
			}
		}
		return toJson(body);
	}

	/** POST /api/appointments (expects 201); returns the new id. */
	protected String createAppointment(ApiClient client, String patientId, Instant startsAt) throws Exception {
		ResultActions result = client.post("/api/appointments", appointmentBody(patientId, startsAt, 30));
		result.andExpect(status().isCreated());
		return body(result).get("id").asString();
	}

	/** An appointment that already happened: it cannot be booked through the API, so a future one is moved back. */
	protected String createPastAppointment(ApiClient client, String patientId, Instant startsAt, int minutes) throws Exception {
		String id = createAppointment(client, patientId, futureSlot());
		jdbc.sql("UPDATE appointment SET starts_at = :s, ends_at = :e WHERE id = :id")
				.param("s", Timestamp.from(startsAt)).param("e", Timestamp.from(startsAt.plus(Duration.ofMinutes(minutes))))
				.param("id", UUID.fromString(id)).update();
		return id;
	}

	protected void forceStatus(String appointmentId, String status) {
		jdbc.sql("UPDATE appointment SET status = :s WHERE id = :id").param("s", status)
				.param("id", UUID.fromString(appointmentId)).update();
	}

	protected String statusOf(String appointmentId) {
		return jdbc.sql("SELECT status FROM appointment WHERE id = :id").param("id", UUID.fromString(appointmentId))
				.query(String.class).single();
	}

	/** Runs a count query whose placeholders are {@code :p1, :p2, ...}. */
	protected long count(String sql, Object... params) {
		var spec = jdbc.sql(sql);
		for (int i = 0; i < params.length; i++) {
			spec = spec.param("p" + (i + 1), params[i]);
		}
		return spec.query(Long.class).single();
	}
}
