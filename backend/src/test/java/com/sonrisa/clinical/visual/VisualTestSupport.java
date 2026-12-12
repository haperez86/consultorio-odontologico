package com.sonrisa.clinical.visual;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

/**
 * Helpers for the visual clinical tests. The clinical record and its encounters are seeded through SQL so these
 * tests do not depend on the endpoints of the core clinical block. All data is synthetic.
 */
abstract class VisualTestSupport extends AbstractIntegrationTest {

	/** A logged-in dentist with its user id and email. */
	record Dentist(ApiClient client, UUID id, String email) {
	}

	/** A patient with an open clinical record and one OPEN encounter authored by {@code dentist}. */
	record Scenario(Dentist dentist, String patientId, UUID recordId, UUID encounterId) {

		String base() {
			return "/api/patients/" + patientId + "/clinical-record";
		}
	}

	@Autowired
	protected JsonMapper json;

	protected Dentist newDentist() throws Exception {
		String email = createUser("DENTIST");
		UUID id = jdbc.sql("SELECT id FROM app_user WHERE email = :e").param("e", email).query(UUID.class).single();
		return new Dentist(loggedIn(email), id, email);
	}

	protected ApiClient admin() throws Exception {
		return loggedIn(createUser("ADMIN"));
	}

	protected ApiClient assistant() throws Exception {
		return loggedIn(createUser("ASSISTANT"));
	}

	protected JsonNode body(ResultActions result) throws Exception {
		return json.readTree(result.andReturn().getResponse().getContentAsString());
	}

	protected String toJson(Map<String, ?> map) {
		return json.writeValueAsString(map);
	}

	protected static Map<String, Object> map(Object... pairs) {
		Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) {
			m.put((String) pairs[i], pairs[i + 1]);
		}
		return m;
	}

	/** Creates a synthetic active patient through the API (as an assistant) and returns its id. */
	protected String createPatient() throws Exception {
		Map<String, Object> body = map("documentType", "CC",
				"documentNumber", String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L)),
				"firstName", "Paciente", "lastName", "Prueba", "birthDate", "1990-05-10", "phone", "300 000 0000");
		return body(assistant().post("/api/patients", toJson(body)).andExpect(status().isCreated())).get("id")
				.asString();
	}

	protected UUID openRecord(String patientId, UUID openedBy) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)")
				.param("id", id).param("p", UUID.fromString(patientId)).param("u", openedBy).update();
		return id;
	}

	protected UUID openEncounter(UUID recordId, UUID professionalId) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO clinical_encounter (id, record_id, professional_id, reason)
				VALUES (:id, :r, :u, 'Consulta de prueba')""")
				.param("id", id).param("r", recordId).param("u", professionalId).update();
		return id;
	}

	protected void closeEncounter(UUID encounterId, UUID closedBy) {
		jdbc.sql("UPDATE clinical_encounter SET status = 'CLOSED', closed_at = now(), closed_by = :u WHERE id = :id")
				.param("u", closedBy).param("id", encounterId).update();
	}

	protected void deactivatePatient(String patientId) {
		jdbc.sql("UPDATE patient SET status = 'INACTIVE', deactivated_at = now(), deactivation_reason = 'prueba' "
				+ "WHERE id = :id").param("id", UUID.fromString(patientId)).update();
	}

	protected Scenario scenario() throws Exception {
		Dentist dentist = newDentist();
		String patientId = createPatient();
		UUID recordId = openRecord(patientId, dentist.id());
		return new Scenario(dentist, patientId, recordId, openEncounter(recordId, dentist.id()));
	}

	protected ResultActions postFinding(Scenario s, Object tooth, String surface, String condition, String notes)
			throws Exception {
		Map<String, Object> body = map("encounterId", s.encounterId().toString(), "toothCode", tooth,
				"conditionCode", condition);
		if (surface != null) {
			body.put("surface", surface);
		}
		if (notes != null) {
			body.put("notes", notes);
		}
		return s.dentist().client().post(s.base() + "/odontogram/findings", toJson(body));
	}

	protected String finding(Scenario s, int tooth, String surface, String condition) throws Exception {
		return body(postFinding(s, tooth, surface, condition, null).andExpect(status().isCreated())).get("id")
				.asString();
	}

	protected ResultActions postDiagnosis(Scenario s, String description) throws Exception {
		return s.dentist().client().post(s.base() + "/diagnoses",
				toJson(map("encounterId", s.encounterId().toString(), "description", description)));
	}

	protected String diagnosis(Scenario s, String description) throws Exception {
		return body(postDiagnosis(s, description).andExpect(status().isCreated())).get("id").asString();
	}

	protected String createService(String name) throws Exception {
		return body(admin().post("/api/services", "{\"name\":\"" + name + " " + uniqueToken() + "\"}")
				.andExpect(status().isCreated())).get("id").asString();
	}

	protected static String uniqueToken() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	protected long auditDetailsContaining(String text) {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE CAST(details AS text) LIKE :t")
				.param("t", "%" + text + "%").query(Long.class).single();
	}
}
