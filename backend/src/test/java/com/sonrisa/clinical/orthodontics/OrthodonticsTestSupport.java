package com.sonrisa.clinical.orthodontics;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.test.web.servlet.ResultActions;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Shared fixtures for the orthodontic values tests (V20). Everything is synthetic. */
abstract class OrthodonticsTestSupport extends AbstractIntegrationTest {

	static final JsonMapper JSON = JsonMapper.builder().build();
	static final String[] KEYS = { "orthodontic_diagnosis", "skeletal_class", "molar_class", "involved_teeth", "estimated_treatment_time" };

	record Dentist(ApiClient client, UUID id, String email) {
	}

	Dentist dentist() throws Exception {
		String email = createUser("DENTIST");
		return new Dentist(loggedIn(email), users.findByEmail(email).orElseThrow().id(), email);
	}

	UUID patient() {
		UUID id = UUID.randomUUID();
		UUID owner = users.findByEmail(createUser("ADMIN")).orElseThrow().id();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name,
				                     name_key, search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01', '3000000000', :u)
				""").param("id", id).param("n", "O" + id.toString().substring(0, 8)).param("u", owner).update();
		return id;
	}

	UUID record(UUID patient, UUID openedBy) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", id).param("p", patient)
				.param("u", openedBy).update();
		return id;
	}

	/** A patient with an open clinical record. */
	UUID patientWithRecord(Dentist dentist) {
		UUID patient = patient();
		record(patient, dentist.id());
		return patient;
	}

	static String base(UUID patient) {
		return "/api/patients/" + patient + "/clinical-record/orthodontics";
	}

	static String text(int expected, String text) {
		return "{\"expectedVersionNo\":" + expected + ",\"valueKind\":\"VALUE\",\"valueText\":" + JSON.writeValueAsString(text) + "}";
	}

	static String teeth(int expected, String teethJson) {
		return "{\"expectedVersionNo\":" + expected + ",\"valueKind\":\"VALUE\",\"teeth\":" + teethJson + "}";
	}

	static String notApplicable(int expected, String full, String printed) {
		return "{\"expectedVersionNo\":" + expected + ",\"valueKind\":\"NOT_APPLICABLE\",\"justification\":" + JSON.writeValueAsString(full)
				+ ",\"printedJustification\":" + JSON.writeValueAsString(printed) + "}";
	}

	JsonNode json(ResultActions result) throws Exception {
		return JSON.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	ResultActions put(Dentist d, UUID patient, String key, String body) throws Exception {
		return d.client().put(base(patient) + "/" + key, body);
	}

	ResultActions confirm(Dentist d, UUID patient, String key, int versionNo) throws Exception {
		return d.client().post(base(patient) + "/" + key + "/confirm", "{\"versionNo\":" + versionNo + "}");
	}

	JsonNode state(Dentist d, UUID patient) throws Exception {
		return json(d.client().get(base(patient)).andExpect(status().isOk()));
	}

	JsonNode field(Dentist d, UUID patient, String key) throws Exception {
		for (JsonNode f : state(d, patient).get("fields")) {
			if (f.get("fieldKey").asString().equals(key)) {
				return f;
			}
		}
		throw new AssertionError(key);
	}

	/** Enters a value (expecting 200) and returns the new version number. */
	int enter(Dentist d, UUID patient, String key, String body) throws Exception {
		return json(put(d, patient, key, body).andExpect(status().isOk())).get("current").get("versionNo").asInt();
	}

	static String valueBodyFor(String key, int expected) {
		return "involved_teeth".equals(key) ? teeth(expected, "[11,21]") : text(expected, "Texto sintetico de " + key);
	}

	/** Enters and individually confirms the five values (version 1 each). */
	void fillAllConfirmed(Dentist d, UUID patient) throws Exception {
		for (String key : KEYS) {
			int version = enter(d, patient, key, valueBodyFor(key, 0));
			confirm(d, patient, key, version).andExpect(status().isOk());
		}
	}
}
