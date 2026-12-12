package com.sonrisa.clinical.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

import com.sonrisa.support.ApiClient;

/** Record, anamnesis, allergies, medications, IDOR, inactive patients and audit hygiene. */
class ClinicalRecordTest extends ClinicalCoreTestSupport {

	@Test
	void openingIsIdempotentAndTheSummaryReflectsTheRecord() throws Exception {
		ApiClient assistant = assistant();
		ApiClient dentist = dentist();
		String patient = createPatient(assistant);

		dentist.get(base(patient)).andExpect(status().isOk()).andExpect(jsonPath("$.opened").value(false));
		JsonNode first = body(dentist.post(base(patient), null).andExpect(status().isCreated())
				.andExpect(jsonPath("$.opened").value(true)).andExpect(jsonPath("$.counts.encounters").value(0))
				.andExpect(jsonPath("$.anamnesisVersion").isEmpty()).andExpect(jsonPath("$.openEncounter").isEmpty()));
		JsonNode second = body(dentist.post(base(patient), null).andExpect(status().isOk()));
		assertThat(second.get("recordId").asString()).isEqualTo(first.get("recordId").asString());
		dentist.get(base(patient)).andExpect(status().isOk()).andExpect(jsonPath("$.opened").value(true));
		assertThat(count("SELECT count(*) FROM clinical_record WHERE patient_id = :p1", UUID.fromString(patient)))
				.isEqualTo(1);

		dentist.get(base(UUID.randomUUID().toString())).andExpect(status().isNotFound());
		dentist.post(base(UUID.randomUUID().toString()), null).andExpect(status().isNotFound());
	}

	@Test
	void anamnesisIsVersionedAndValidated() throws Exception {
		ApiClient dentist = dentist();
		String patient = patientWithRecord(assistant(), dentist);
		String url = base(patient) + "/anamnesis";

		dentist.get(url).andExpect(status().isOk()).andExpect(jsonPath("$.current").isEmpty())
				.andExpect(jsonPath("$.history.length()").value(0));
		dentist.post(url, "{}").andExpect(status().isBadRequest());
		dentist.post(url, "{\"chiefComplaint\":\"   \"}").andExpect(status().isBadRequest());
		dentist.post(url, "{\"chiefComplaint\":\"x\",\"pregnancyWeeks\":46}").andExpect(status().isBadRequest());
		dentist.post(url, "{\"chiefComplaint\":\"x\",\"conditions\":[\"\"]}").andExpect(status().isBadRequest());
		String tooMany = "[" + String.join(",", java.util.Collections.nCopies(31, "\"c\"")) + "]";
		dentist.post(url, "{\"chiefComplaint\":\"x\",\"conditions\":" + tooMany + "}")
				.andExpect(status().isBadRequest());

		dentist.post(url, "{\"chiefComplaint\":\"Dolor de prueba\",\"conditions\":[\"Condicion A\"]}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.version").value(1))
				.andExpect(jsonPath("$.author.id").isNotEmpty());
		dentist.post(url, "{\"habits\":\"Habito de prueba\",\"conditions\":[\"Condicion B\",\"Condicion C\"],\"pregnancyWeeks\":12}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.version").value(2));

		dentist.get(url).andExpect(status().isOk()).andExpect(jsonPath("$.current.version").value(2))
				.andExpect(jsonPath("$.history.length()").value(2)).andExpect(jsonPath("$.history[0].version").value(2))
				.andExpect(jsonPath("$.history[1].version").value(1))
				.andExpect(jsonPath("$.history[1].conditions[0]").value("Condicion A"));
		dentist.get(base(patient)).andExpect(jsonPath("$.anamnesisVersion").value(2))
				.andExpect(jsonPath("$.alerts.conditions.length()").value(2))
				.andExpect(jsonPath("$.alerts.conditions[0]").value("Condicion B"));
	}

	@Test
	void anamnesisCanBeLinkedOnlyToAnOpenEncounterOfTheAuthor() throws Exception {
		ApiClient dentist = dentist();
		String patient = patientWithRecord(assistant(), dentist);
		String url = base(patient) + "/anamnesis";
		dentist.post(url, "{\"chiefComplaint\":\"x\",\"encounterId\":\"" + UUID.randomUUID() + "\"}")
				.andExpect(status().isNotFound());
		String encounter = openEncounter(dentist, patient, "Control de prueba");
		dentist.post(url, "{\"chiefComplaint\":\"x\",\"encounterId\":\"" + encounter + "\"}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.encounterId").value(encounter));
		dentist().post(url, "{\"chiefComplaint\":\"x\",\"encounterId\":\"" + encounter + "\"}")
				.andExpect(status().isForbidden());
	}

	@Test
	void allergiesAreEndedOnceAndNeverDeleted() throws Exception {
		ApiClient dentist = dentist();
		String patient = patientWithRecord(assistant(), dentist);
		String url = base(patient) + "/allergies";

		dentist.post(url, "{\"substance\":\"\"}").andExpect(status().isBadRequest());
		String id = body(dentist.post(url, "{\"substance\":\"Sustancia de prueba\",\"reaction\":\"Reaccion\"}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.endedAt").isEmpty())).get("id").asString();
		dentist.get(base(patient)).andExpect(jsonPath("$.alerts.allergies.length()").value(1))
				.andExpect(jsonPath("$.alerts.allergies[0].substance").value("Sustancia de prueba"));

		dentist.post(url + "/" + id + "/end", "{\"reason\":\"abc\"}").andExpect(status().isBadRequest());
		dentist.post(url + "/" + id + "/end", "{\"reason\":\"Se descartó la alergia\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.endedAt").isNotEmpty()).andExpect(jsonPath("$.endReason").value("Se descartó la alergia"));
		dentist.post(url + "/" + id + "/end", "{\"reason\":\"Otro motivo valido\"}").andExpect(status().isConflict());
		dentist.post(url + "/" + UUID.randomUUID() + "/end", "{\"reason\":\"Otro motivo valido\"}")
				.andExpect(status().isNotFound());

		dentist.get(url + "?active=true").andExpect(jsonPath("$.length()").value(0));
		dentist.get(url + "?active=false").andExpect(jsonPath("$.length()").value(1));
		dentist.get(url).andExpect(jsonPath("$.length()").value(1));
		dentist.get(base(patient)).andExpect(jsonPath("$.alerts.allergies.length()").value(0));
	}

	@Test
	void medicationsAreEndedOnce() throws Exception {
		ApiClient dentist = dentist();
		String patient = patientWithRecord(assistant(), dentist);
		String url = base(patient) + "/medications";
		dentist.post(url, "{}").andExpect(status().isBadRequest());
		String id = body(dentist.post(url, "{\"name\":\"Medicamento de prueba\",\"dose\":\"1 al día\"}")
				.andExpect(status().isCreated())).get("id").asString();
		dentist.get(base(patient)).andExpect(jsonPath("$.alerts.medications.length()").value(1));
		dentist.post(url + "/" + id + "/end", "{\"reason\":\"Tratamiento terminado\"}").andExpect(status().isOk());
		dentist.post(url + "/" + id + "/end", "{\"reason\":\"Tratamiento terminado\"}")
				.andExpect(status().isConflict());
		dentist.get(base(patient)).andExpect(jsonPath("$.alerts.medications.length()").value(0));
	}

	@Test
	void resourcesOfAnotherPatientAreNotFound() throws Exception {
		ApiClient assistant = assistant();
		ApiClient dentist = dentist();
		String patientA = patientWithRecord(assistant, dentist);
		String patientB = patientWithRecord(assistant, dentist);
		String allergy = body(dentist.post(base(patientA) + "/allergies", "{\"substance\":\"Sustancia A\"}")
				.andExpect(status().isCreated())).get("id").asString();
		String medication = body(dentist.post(base(patientA) + "/medications", "{\"name\":\"Medicamento A\"}")
				.andExpect(status().isCreated())).get("id").asString();
		String encounter = openEncounter(dentist, patientA, "Atención de A");

		String b = base(patientB);
		dentist.post(b + "/allergies/" + allergy + "/end", "{\"reason\":\"Motivo valido\"}")
				.andExpect(status().isNotFound());
		dentist.post(b + "/medications/" + medication + "/end", "{\"reason\":\"Motivo valido\"}")
				.andExpect(status().isNotFound());
		dentist.get(b + "/encounters/" + encounter).andExpect(status().isNotFound());
		dentist.put(b + "/encounters/" + encounter, "{\"reason\":\"x\",\"version\":1}").andExpect(status().isNotFound());
		dentist.put(b + "/encounters/" + encounter + "/exam", "{}").andExpect(status().isNotFound());
		dentist.post(b + "/encounters/" + encounter + "/procedures", "{\"description\":\"x\"}")
				.andExpect(status().isNotFound());
		dentist.post(b + "/encounters/" + encounter + "/close", "{\"version\":1}").andExpect(status().isNotFound());
		dentist.post(b + "/addenda", "{\"targetType\":\"ENCOUNTER\",\"targetId\":\"" + encounter
				+ "\",\"reason\":\"Motivo valido\",\"content\":\"x\"}").andExpect(status().isNotFound());
		dentist.get(b + "/allergies").andExpect(jsonPath("$.length()").value(0));
		dentist.get(b + "/encounters").andExpect(jsonPath("$.totalElements").value(0));
		// Patient without a record: 404 on the sub-resources.
		String patientC = createPatient(assistant);
		dentist.get(base(patientC) + "/allergies").andExpect(status().isNotFound());
		dentist.post(base(patientC) + "/encounters", "{\"reason\":\"x\"}").andExpect(status().isNotFound());
	}

	@Test
	void inactivePatientsAreReadOnly() throws Exception {
		ApiClient assistant = assistant();
		ApiClient dentist = dentist();
		String patient = patientWithRecord(assistant, dentist);
		String encounter = openEncounter(dentist, patient, "Atención abierta");
		String allergy = body(dentist.post(base(patient) + "/allergies", "{\"substance\":\"Sustancia\"}")
				.andExpect(status().isCreated())).get("id").asString();
		deactivatePatient(patient);

		dentist.get(base(patient)).andExpect(status().isOk()).andExpect(jsonPath("$.opened").value(true));
		dentist.get(base(patient) + "/encounters/" + encounter).andExpect(status().isOk());
		dentist.get(base(patient) + "/allergies").andExpect(status().isOk());
		dentist.post(base(patient) + "/allergies", "{\"substance\":\"Otra\"}").andExpect(status().isConflict());
		dentist.post(base(patient) + "/allergies/" + allergy + "/end", "{\"reason\":\"Motivo valido\"}")
				.andExpect(status().isConflict());
		dentist.post(base(patient) + "/anamnesis", "{\"chiefComplaint\":\"x\"}").andExpect(status().isConflict());
		dentist.put(base(patient) + "/encounters/" + encounter, "{\"reason\":\"x\",\"version\":1}")
				.andExpect(status().isConflict());
		dentist.post(base(patient) + "/encounters/" + encounter + "/close", "{\"version\":1}")
				.andExpect(status().isConflict());

		String neverOpened = createPatient(assistant);
		deactivatePatient(neverOpened);
		dentist.post(base(neverOpened), null).andExpect(status().isConflict());
		dentist.get(base(neverOpened)).andExpect(jsonPath("$.opened").value(false));
	}

	@Test
	void auditHoldsIdsAndKindsButNoClinicalText() throws Exception {
		String email = createUser("DENTIST");
		ApiClient dentist = loggedIn(email);
		String patient = createPatient(assistant());
		dentist.post(base(patient), null).andExpect(status().isCreated());
		dentist.post(base(patient) + "/anamnesis", "{\"chiefComplaint\":\"MARCADOR-CLINICO-ANAMNESIS\"}")
				.andExpect(status().isCreated());
		dentist.post(base(patient) + "/allergies", "{\"substance\":\"MARCADOR-CLINICO-ALERGIA\"}")
				.andExpect(status().isCreated());
		dentist.get(base(patient)).andExpect(status().isOk());

		assertThat(auditCount("CLINICAL_RECORD_OPENED", email)).isEqualTo(1);
		assertThat(auditCount("CLINICAL_RECORD_VIEWED", email)).isEqualTo(1);
		assertThat(auditCount("CLINICAL_ENTRY_CREATED", email)).isEqualTo(2);
		List<String> details = jdbc.sql("SELECT details::text FROM audit_event WHERE actor_email = :e")
				.param("e", email).query(String.class).list();
		assertThat(details).isNotEmpty().noneMatch(d -> d.contains("MARCADOR-CLINICO"));
		assertThat(details).anyMatch(d -> d.contains("\"kind\"") && d.contains(patient));
	}
}
