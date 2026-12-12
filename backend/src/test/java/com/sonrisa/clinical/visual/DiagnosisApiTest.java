package com.sonrisa.clinical.visual;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class DiagnosisApiTest extends VisualTestSupport {

	@Test
	void dentistCreatesADiagnosisWithAuthorAndEncounter() throws Exception {
		Scenario s = scenario();
		JsonNode created = body(s.dentist().client().post(s.base() + "/diagnoses",
				toJson(map("encounterId", s.encounterId().toString(), "description", "Pulpitis irreversible",
						"toothCode", 36))).andExpect(status().isCreated()));
		assertThat(created.get("status").asString()).isEqualTo("ACTIVE");
		assertThat(created.get("toothCode").asInt()).isEqualTo(36);
		assertThat(created.get("supersedesId").isNull()).isTrue();
		assertThat(created.get("encounterId").asString()).isEqualTo(s.encounterId().toString());
		assertThat(created.get("author").get("id").asString()).isEqualTo(s.dentist().id().toString());
		s.dentist().client().get(s.base() + "/diagnoses").andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(created.get("id").asString()));
	}

	@Test
	void revisionReplacesTheCurrentEntryAndKeepsTheHistory() throws Exception {
		Scenario s = scenario();
		String first = diagnosis(s, "Caries profunda");
		JsonNode second = body(s.dentist().client().post(s.base() + "/diagnoses/" + first + "/revise",
				toJson(map("encounterId", s.encounterId().toString(), "description", "Caries profunda con pulpitis")))
				.andExpect(status().isCreated()));
		assertThat(second.get("supersedesId").asString()).isEqualTo(first);
		assertThat(second.get("status").asString()).isEqualTo("ACTIVE");

		// Only the current entry is listed; the chain is reachable from any of its members.
		s.dentist().client().get(s.base() + "/diagnoses").andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].id").value(second.get("id").asString()));
		for (String id : new String[] { first, second.get("id").asString() }) {
			s.dentist().client().get(s.base() + "/diagnoses/" + id + "/history").andExpect(status().isOk())
					.andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].id").value(first))
					.andExpect(jsonPath("$[1].id").value(second.get("id").asString()));
		}
	}

	@Test
	void revisingTwiceTheSameDiagnosisIsAConflict() throws Exception {
		Scenario s = scenario();
		String first = diagnosis(s, "Gingivitis");
		String revise = toJson(map("encounterId", s.encounterId().toString(), "description", "Gingivitis leve"));
		s.dentist().client().post(s.base() + "/diagnoses/" + first + "/revise", revise).andExpect(status().isCreated());
		s.dentist().client().post(s.base() + "/diagnoses/" + first + "/revise", revise)
				.andExpect(status().isConflict());
	}

	@Test
	void resolvingMovesTheDiagnosisBetweenStatusFilters() throws Exception {
		Scenario s = scenario();
		String first = diagnosis(s, "Hipersensibilidad");
		JsonNode resolved = body(s.dentist().client().post(s.base() + "/diagnoses/" + first + "/revise",
				toJson(map("encounterId", s.encounterId().toString(), "status", "RESOLVED")))
				.andExpect(status().isCreated()));
		assertThat(resolved.get("description").asString()).isEqualTo("Hipersensibilidad");
		s.dentist().client().get(s.base() + "/diagnoses?status=ACTIVE").andExpect(jsonPath("$.length()").value(0));
		s.dentist().client().get(s.base() + "/diagnoses?status=RESOLVED").andExpect(jsonPath("$.length()").value(1));
		s.dentist().client().get(s.base() + "/diagnoses?status=ALL").andExpect(jsonPath("$.length()").value(1));
		s.dentist().client().get(s.base() + "/diagnoses?status=OTHER").andExpect(status().isBadRequest());
	}

	@Test
	void revisionInALaterEncounterIsAllowed() throws Exception {
		Scenario s = scenario();
		String first = diagnosis(s, "Caries");
		closeEncounter(s.encounterId(), s.dentist().id());
		UUID next = openEncounter(s.recordId(), s.dentist().id());
		s.dentist().client().post(s.base() + "/diagnoses/" + first + "/revise",
				toJson(map("encounterId", next.toString(), "description", "Caries tratada")))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.encounterId").value(next.toString()));
	}

	@Test
	void validationAndClosedEncounterRules() throws Exception {
		Scenario s = scenario();
		String first = diagnosis(s, "Caries");
		postDiagnosis(s, "   ").andExpect(status().isBadRequest());
		postDiagnosis(s, "x".repeat(2001)).andExpect(status().isBadRequest());
		s.dentist().client().post(s.base() + "/diagnoses", toJson(map("encounterId", s.encounterId().toString(),
				"description", "Caries", "toothCode", 19))).andExpect(status().isBadRequest());
		s.dentist().client().post(s.base() + "/diagnoses/" + first + "/revise",
				toJson(map("encounterId", s.encounterId().toString()))).andExpect(status().isBadRequest());
		s.dentist().client().post(s.base() + "/diagnoses/" + first + "/revise",
				toJson(map("encounterId", s.encounterId().toString(), "status", "OTHER")))
				.andExpect(status().isBadRequest());

		closeEncounter(s.encounterId(), s.dentist().id());
		postDiagnosis(s, "Nuevo").andExpect(status().isConflict());
		s.dentist().client().post(s.base() + "/diagnoses/" + first + "/revise",
				toJson(map("encounterId", s.encounterId().toString(), "description", "Cambio")))
				.andExpect(status().isConflict());
	}

	@Test
	void onlyTheAuthorOfTheEncounterCanWriteAndInactivePatientsAreReadOnly() throws Exception {
		Scenario s = scenario();
		Dentist other = newDentist();
		other.client().post(s.base() + "/diagnoses", toJson(map("encounterId", s.encounterId().toString(),
				"description", "Ajeno"))).andExpect(status().isForbidden());
		// Reading is allowed to any dentist.
		other.client().get(s.base() + "/diagnoses").andExpect(status().isOk());
		diagnosis(s, "Propio");
		deactivatePatient(s.patientId());
		postDiagnosis(s, "Con paciente inactivo").andExpect(status().isConflict());
		s.dentist().client().get(s.base() + "/diagnoses").andExpect(jsonPath("$.length()").value(1));
	}

	@Test
	void diagnosesAreResolvedThroughThePatientOfTheUrl() throws Exception {
		Scenario a = scenario();
		String diagnosisA = diagnosis(a, "Diagnóstico de A");
		String patientB = createPatient();
		openRecord(patientB, a.dentist().id());
		String baseB = "/api/patients/" + patientB + "/clinical-record";
		a.dentist().client().get(baseB + "/diagnoses").andExpect(jsonPath("$.length()").value(0));
		a.dentist().client().get(baseB + "/diagnoses/" + diagnosisA + "/history").andExpect(status().isNotFound());
		a.dentist().client().post(baseB + "/diagnoses/" + diagnosisA + "/revise",
				toJson(map("encounterId", a.encounterId().toString(), "description", "Intento")))
				.andExpect(status().isNotFound());
		a.dentist().client().post(baseB + "/diagnoses", toJson(map("encounterId", a.encounterId().toString(),
				"description", "Intento"))).andExpect(status().isNotFound());
	}

	@Test
	void databaseRejectsUpdateAndDeleteOfDiagnoses() throws Exception {
		Scenario s = scenario();
		UUID id = UUID.fromString(diagnosis(s, "Caries"));
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinical_diagnosis SET status = 'RESOLVED' WHERE id = :id")
				.param("id", id).update()).hasMessageContaining("append");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM clinical_diagnosis WHERE id = :id").param("id", id).update())
				.hasMessageContaining("append");
	}

	@Test
	void auditRecordsIdsAndKindsButNeverTheDiagnosisText() throws Exception {
		Scenario s = scenario();
		String secret = "DX-SECRETO-" + uniqueToken();
		String id = diagnosis(s, secret);
		s.dentist().client().post(s.base() + "/diagnoses/" + id + "/revise",
				toJson(map("encounterId", s.encounterId().toString(), "description", secret + "-v2")))
				.andExpect(status().isCreated());
		assertThat(auditCount("CLINICAL_ENTRY_CREATED", s.dentist().email())).isEqualTo(2);
		assertThat(auditDetailsContaining(secret)).isZero();
		assertThat(jdbc.sql("""
				SELECT count(*) FROM audit_event WHERE actor_email = :e AND CAST(details AS text) LIKE '%DIAGNOSIS%'""")
				.param("e", s.dentist().email()).query(Long.class).single()).isEqualTo(2);
	}
}
