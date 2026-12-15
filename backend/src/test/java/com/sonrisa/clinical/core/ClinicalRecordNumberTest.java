package com.sonrisa.clinical.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.ApiClient;

/** Assigning and reading the permanent clinical record number through the API (V17). Synthetic data only. */
class ClinicalRecordNumberTest extends ClinicalCoreTestSupport {

	private static String assign(String mode, String number, boolean confirmed) {
		return "{\"mode\":\"" + mode + "\",\"number\":" + (number == null ? "null" : "\"" + number + "\"") + ",\"confirmed\":" + confirmed + "}";
	}

	/** A record that exists since before V17: inserted directly, so its number is NULL. */
	private String legacyRecord(String patient) {
		UUID opener = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", UUID.randomUUID())
				.param("p", UUID.fromString(patient)).param("u", opener).update();
		return patient;
	}

	@Test
	void aNewRecordGetsTheNextAutomaticNumberWhenItIsOpened() throws Exception {
		ApiClient dentist = dentist();
		String a = createPatient(assistant());
		String b = createPatient(assistant());
		String first = body(dentist.post(base(a), null).andExpect(status().isCreated())).get("recordNumber").asString();
		String second = body(dentist.post(base(b), null).andExpect(status().isCreated())).get("recordNumber").asString();
		assertThat(first).matches("HC-\\d{6,}");
		assertThat(second).matches("HC-\\d{6,}").isNotEqualTo(first);
		// opening again does not number again
		dentist.post(base(a), null).andExpect(status().isOk()).andExpect(jsonPath("$.recordNumber").value(first))
				.andExpect(jsonPath("$.recordNumberSource").value("SEQUENCE"));
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'CLINICAL_RECORD_NUMBER_ASSIGNED' AND details->>'patientId' IN (:p1, :p2)",
				a, b)).isEqualTo(2);
	}

	@Test
	void anExistingRecordStaysWithoutNumberUntilTheDentistAssignsIt() throws Exception {
		ApiClient dentist = dentist();
		String patient = legacyRecord(createPatient(assistant()));
		dentist.get(base(patient)).andExpect(status().isOk()).andExpect(jsonPath("$.opened").value(true))
				.andExpect(jsonPath("$.recordNumber").isEmpty()).andExpect(jsonPath("$.recordNumberSource").isEmpty());
		dentist.post(base(patient), null).andExpect(status().isOk()).andExpect(jsonPath("$.recordNumber").isEmpty());

		dentist.post(base(patient) + "/number", assign("PHYSICAL", "H-4521", true)).andExpect(status().isOk())
				.andExpect(jsonPath("$.recordNumber").value("H-4521")).andExpect(jsonPath("$.recordNumberSource").value("PHYSICAL"));
		dentist.get(base(patient)).andExpect(jsonPath("$.recordNumber").value("H-4521"));
		assertThat(jdbc.sql("""
				SELECT (details->>'recordNumber') || '/' || (details->>'source') || '/' || (actor_user_id IS NOT NULL)::text FROM audit_event
				 WHERE event_type = 'CLINICAL_RECORD_NUMBER_ASSIGNED' AND details->>'patientId' = :p""").param("p", patient)
				.query(String.class).single()).isEqualTo("H-4521/PHYSICAL/true");
	}

	@Test
	void anExistingRecordCanTakeTheNextAutomaticNumberIndividually() throws Exception {
		ApiClient dentist = dentist();
		String patient = legacyRecord(createPatient(assistant()));
		dentist.post(base(patient) + "/number", assign("SEQUENCE", null, true)).andExpect(status().isOk())
				.andExpect(jsonPath("$.recordNumber").value(org.hamcrest.Matchers.matchesPattern("HC-\\d{6,}")))
				.andExpect(jsonPath("$.recordNumberSource").value("SEQUENCE"));
	}

	@Test
	void theAssignmentNeedsExplicitConfirmationAndValidInput() throws Exception {
		ApiClient dentist = dentist();
		String patient = legacyRecord(createPatient(assistant()));
		String url = base(patient) + "/number";
		dentist.post(url, assign("SEQUENCE", null, false)).andExpect(status().isBadRequest());
		dentist.post(url, assign("PHYSICAL", "H-1", false)).andExpect(status().isBadRequest());
		dentist.post(url, assign("OTHER", "H-1", true)).andExpect(status().isBadRequest());
		dentist.post(url, "{\"confirmed\":true}").andExpect(status().isBadRequest());
		for (String bad : List.of("H 4521", " H-1", "HC-000009", "hc-9", "", "-1", "H".repeat(31), "Ñandú")) {
			dentist.post(url, assign("PHYSICAL", bad, true)).andExpect(status().isBadRequest());
		}
		dentist.post(url, assign("PHYSICAL", null, true)).andExpect(status().isBadRequest());
		dentist.get(base(patient)).andExpect(jsonPath("$.recordNumber").isEmpty());
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'CLINICAL_RECORD_NUMBER_ASSIGNED' AND details->>'patientId' = :p1", patient))
				.isZero();
	}

	@Test
	void aSecondAssignmentAndADuplicateAreConflictsAndTheNumberNeverChanges() throws Exception {
		ApiClient dentist = dentist();
		String one = legacyRecord(createPatient(assistant()));
		String two = legacyRecord(createPatient(assistant()));
		String number = "DUP-" + UUID.randomUUID().toString().substring(0, 8);
		dentist.post(base(one) + "/number", assign("PHYSICAL", number, true)).andExpect(status().isOk());
		dentist.post(base(one) + "/number", assign("PHYSICAL", "OTRO-1", true)).andExpect(status().isConflict());
		dentist.post(base(one) + "/number", assign("SEQUENCE", null, true)).andExpect(status().isConflict());
		dentist.post(base(two) + "/number", assign("PHYSICAL", number.toLowerCase(), true)).andExpect(status().isConflict());
		dentist.get(base(one)).andExpect(jsonPath("$.recordNumber").value(number));
		dentist.get(base(two)).andExpect(jsonPath("$.recordNumber").isEmpty());
	}

	@Test
	void aMissingRecordOrPatientIsNotFoundAndAnInactivePatientIsReadOnly() throws Exception {
		ApiClient dentist = dentist();
		String noRecord = createPatient(assistant());
		dentist.post(base(noRecord) + "/number", assign("SEQUENCE", null, true)).andExpect(status().isNotFound());
		dentist.post(base(UUID.randomUUID().toString()) + "/number", assign("SEQUENCE", null, true)).andExpect(status().isNotFound());
		String inactive = legacyRecord(createPatient(assistant()));
		deactivatePatient(inactive);
		dentist.post(base(inactive) + "/number", assign("SEQUENCE", null, true)).andExpect(status().isConflict());
	}

	@Test
	void onlyTheRolesWithClinicalWriteCanAssignAndTheRealMatrixGivesItJustToTheDentist() throws Exception {
		assertThat(jdbc.sql("SELECT role_code FROM app_role_permission WHERE permission_code = 'clinical:write' ORDER BY 1")
				.query(String.class).list()).containsExactly("DENTIST");
		String patient = legacyRecord(createPatient(assistant()));
		String url = base(patient) + "/number";
		for (ApiClient other : List.of(assistant(), admin(), nobody())) {
			other.post(url, assign("SEQUENCE", null, true)).andExpect(status().isForbidden());
		}
		assertThat(jdbc.sql("SELECT record_number FROM clinical_record WHERE patient_id = :p").param("p", UUID.fromString(patient))
				.query(String.class).optional()).isEmpty();
	}
}
