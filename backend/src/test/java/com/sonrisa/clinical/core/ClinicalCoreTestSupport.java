package com.sonrisa.clinical.core;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

/** Helpers for the clinical core tests (synthetic data only). */
abstract class ClinicalCoreTestSupport extends AbstractIntegrationTest {

	private static final AtomicInteger SLOTS = new AtomicInteger();
	private static final Instant SLOT_BASE = Instant.parse("2060-01-01T00:00:00Z");

	@Autowired
	protected JsonMapper json;

	/** A free appointment slot far from the ones the agenda tests use. */
	protected static Instant slot() {
		return SLOT_BASE.plus(Duration.ofHours(3L * SLOTS.incrementAndGet()));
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

	protected static String base(String patientId) {
		return "/api/patients/" + patientId + "/clinical-record";
	}

	/** Creates a synthetic active patient through the API; returns its id. */
	protected String createPatient(ApiClient assistant) throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("documentType", "CC");
		body.put("documentNumber", String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L)));
		body.put("firstName", "Paciente");
		body.put("lastName", "Prueba");
		body.put("birthDate", "1990-05-10");
		body.put("phone", "300 000 0000");
		return body(assistant.post("/api/patients", toJson(body)).andExpect(status().isCreated())).get("id")
				.asString();
	}

	/** Creates a patient and opens its clinical record as {@code dentist}; returns the patient id. */
	protected String patientWithRecord(ApiClient assistant, ApiClient dentist) throws Exception {
		String patient = createPatient(assistant);
		dentist.post(base(patient), null).andExpect(status().isCreated());
		return patient;
	}

	/** Opens an encounter as {@code dentist}; returns its id. */
	protected String openEncounter(ApiClient dentist, String patient, String reason) throws Exception {
		return body(dentist.post(base(patient) + "/encounters", "{\"reason\":\"" + reason + "\"}")
				.andExpect(status().isCreated())).get("id").asString();
	}

	protected void deactivatePatient(String patientId) {
		jdbc.sql("UPDATE patient SET status = 'INACTIVE', deactivated_at = now() WHERE id = :id")
				.param("id", UUID.fromString(patientId)).update();
	}

	protected String recordId(String patientId) {
		return jdbc.sql("SELECT id FROM clinical_record WHERE patient_id = :p").param("p", UUID.fromString(patientId))
				.query(UUID.class).single().toString();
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
