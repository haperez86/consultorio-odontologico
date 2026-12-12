package com.sonrisa.clinical.visual;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

import com.sonrisa.support.ApiClient;

class OdontogramApiTest extends VisualTestSupport {

	@Test
	void catalogListsActiveProposedConditionsOrdered() throws Exception {
		Dentist d = newDentist();
		JsonNode list = body(d.client().get("/api/clinical/tooth-conditions").andExpect(status().isOk()));
		assertThat(list.size()).isGreaterThanOrEqualTo(11);
		assertThat(list.get(0).get("code").asString()).isEqualTo("SANO");
		JsonNode caries = null;
		for (JsonNode c : list) {
			if (c.get("code").asString().equals("CARIES")) {
				caries = c;
			}
		}
		assertThat(caries).isNotNull();
		assertThat(caries.get("appliesTo").asString()).isEqualTo("SURFACE");
		assertThat(caries.get("category").asString()).isEqualTo("FINDING");
		assertThat(caries.get("validated").asBoolean()).isFalse();
	}

	@Test
	void odontogramReturnsEveryToothOfTheRequestedDentition() throws Exception {
		Scenario s = scenario();
		JsonNode adult = body(s.dentist().client().get(s.base() + "/odontogram").andExpect(status().isOk()));
		assertThat(adult.get("dentition").asString()).isEqualTo("ADULT");
		assertThat(adult.get("teeth").size()).isEqualTo(32);
		assertThat(adult.get("teeth").get(0).get("code").asInt()).isEqualTo(11);
		assertThat(adult.get("teeth").get(31).get("code").asInt()).isEqualTo(48);
		assertThat(adult.get("teeth").get(0).get("whole").isNull()).isTrue();
		assertThat(adult.get("teeth").get(0).get("surfaces").size()).isZero();

		JsonNode temporary = body(s.dentist().client().get(s.base() + "/odontogram?dentition=TEMPORARY")
				.andExpect(status().isOk()));
		assertThat(temporary.get("teeth").size()).isEqualTo(20);
		assertThat(temporary.get("teeth").get(0).get("code").asInt()).isEqualTo(51);
		assertThat(temporary.get("teeth").get(19).get("code").asInt()).isEqualTo(85);

		s.dentist().client().get(s.base() + "/odontogram?dentition=OTHER").andExpect(status().isBadRequest());
	}

	@Test
	void odontogramReflectsTheCurrentFindingAfterReplacements() throws Exception {
		Scenario s = scenario();
		String first = finding(s, 16, "O", "CARIES");
		finding(s, 16, "M", "CARIES");
		String whole = finding(s, 16, null, "CORONA");
		JsonNode replaced = body(postFinding(s, 16, "O", "OBTURACION", "nota de prueba").andExpect(status().isCreated()));
		assertThat(replaced.get("supersedesId").asString()).isEqualTo(first);
		assertThat(replaced.get("conditionName").asString()).isEqualTo("Obturación / restauración");
		assertThat(replaced.get("author").get("id").asString()).isEqualTo(s.dentist().id().toString());
		assertThat(replaced.get("author").get("displayName").asString()).isNotBlank();
		assertThat(replaced.get("encounterId").asString()).isEqualTo(s.encounterId().toString());

		JsonNode tooth = null;
		for (JsonNode t : body(s.dentist().client().get(s.base() + "/odontogram").andExpect(status().isOk()))
				.get("teeth")) {
			if (t.get("code").asInt() == 16) {
				tooth = t;
			}
		}
		assertThat(tooth).isNotNull();
		assertThat(tooth.get("surfaces").get("O").get("conditionCode").asString()).isEqualTo("OBTURACION");
		assertThat(tooth.get("surfaces").get("M").get("conditionCode").asString()).isEqualTo("CARIES");
		assertThat(tooth.get("surfaces").has("D")).isFalse();
		// A whole-tooth finding never replaces a surface finding, and the other way round.
		assertThat(tooth.get("whole").get("id").asString()).isEqualTo(whole);
	}

	@Test
	void historyKeepsReplacedFindingsInChronologicalOrder() throws Exception {
		Scenario s = scenario();
		String a = finding(s, 26, "O", "CARIES");
		String b = finding(s, 26, "O", "OBTURACION");
		String c = finding(s, 26, null, "AUSENTE");
		finding(s, 27, "O", "CARIES");
		s.dentist().client().get(s.base() + "/odontogram/teeth/26/history").andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(3)).andExpect(jsonPath("$[0].id").value(a))
				.andExpect(jsonPath("$[1].id").value(b)).andExpect(jsonPath("$[1].supersedesId").value(a))
				.andExpect(jsonPath("$[2].id").value(c));
		s.dentist().client().get(s.base() + "/odontogram/teeth/99/history").andExpect(status().isBadRequest());
	}

	@Test
	void temporaryTeethLiveOnlyInTheTemporaryDentition() throws Exception {
		Scenario s = scenario();
		finding(s, 55, "O", "CARIES");
		JsonNode temporary = body(s.dentist().client().get(s.base() + "/odontogram?dentition=TEMPORARY"));
		assertThat(temporary.get("teeth").get(4).get("code").asInt()).isEqualTo(55);
		assertThat(temporary.get("teeth").get(4).get("surfaces").get("O").get("conditionCode").asString())
				.isEqualTo("CARIES");
		JsonNode adult = body(s.dentist().client().get(s.base() + "/odontogram"));
		for (JsonNode t : adult.get("teeth")) {
			assertThat(t.get("surfaces").size()).isZero();
		}
	}

	@Test
	void surfaceAndToothRulesAreEnforced() throws Exception {
		Scenario s = scenario();
		// TOOTH-only condition does not accept a surface; SURFACE-only requires one; BOTH accepts either.
		postFinding(s, 11, "O", "AUSENTE", null).andExpect(status().isBadRequest());
		postFinding(s, 11, null, "CARIES", null).andExpect(status().isBadRequest());
		postFinding(s, 11, null, "FRACTURA", null).andExpect(status().isCreated());
		postFinding(s, 11, "D", "FRACTURA", null).andExpect(status().isCreated());
		// Invalid surface, unknown condition and invalid FDI codes.
		postFinding(s, 11, "X", "CARIES", null).andExpect(status().isBadRequest());
		postFinding(s, 11, "O", "NO_EXISTE", null).andExpect(status().isBadRequest());
		for (int invalid : new int[] { 0, 10, 19, 49, 56, 86, 90, 160 }) {
			postFinding(s, invalid, null, "SANO", null).andExpect(status().isBadRequest());
		}
		postFinding(s, null, null, "SANO", null).andExpect(status().isBadRequest());
		// Deactivated conditions are rejected.
		jdbc.sql("UPDATE tooth_condition SET active = false WHERE code = 'SELLANTE'").update();
		try {
			postFinding(s, 11, "O", "SELLANTE", null).andExpect(status().isBadRequest());
		}
		finally {
			jdbc.sql("UPDATE tooth_condition SET active = true WHERE code = 'SELLANTE'").update();
		}
	}

	@Test
	void findingsRequireAnOpenEncounterOfTheAuthor() throws Exception {
		Scenario s = scenario();
		// Another dentist cannot write in this dentist's encounter.
		Dentist other = newDentist();
		other.client().post(s.base() + "/odontogram/findings", toJson(map("encounterId", s.encounterId().toString(),
				"toothCode", 16, "surface", "O", "conditionCode", "CARIES"))).andExpect(status().isForbidden());
		// Unknown encounter.
		s.dentist().client().post(s.base() + "/odontogram/findings", toJson(map("encounterId",
				UUID.randomUUID().toString(), "toothCode", 16, "surface", "O", "conditionCode", "CARIES")))
				.andExpect(status().isNotFound());
		// Closed encounter.
		closeEncounter(s.encounterId(), s.dentist().id());
		postFinding(s, 16, "O", "CARIES", null).andExpect(status().isConflict());
	}

	@Test
	void inactivePatientIsReadOnly() throws Exception {
		Scenario s = scenario();
		finding(s, 16, "O", "CARIES");
		deactivatePatient(s.patientId());
		postFinding(s, 17, "O", "CARIES", null).andExpect(status().isConflict());
		s.dentist().client().get(s.base() + "/odontogram").andExpect(status().isOk());
		s.dentist().client().get(s.base() + "/odontogram/teeth/16/history").andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1));
	}

	@Test
	void resourcesAreResolvedThroughThePatientOfTheUrl() throws Exception {
		Scenario a = scenario();
		finding(a, 16, "O", "CARIES");
		// Patient B belongs to the same dentist and has its own record.
		String patientB = createPatient();
		UUID recordB = openRecord(patientB, a.dentist().id());
		String baseB = "/api/patients/" + patientB + "/clinical-record";
		ApiClient dentist = a.dentist().client();

		// A's encounter is not reachable through B's URL.
		dentist.post(baseB + "/odontogram/findings", toJson(map("encounterId", a.encounterId().toString(),
				"toothCode", 16, "surface", "O", "conditionCode", "CARIES"))).andExpect(status().isNotFound());
		// B sees none of A's findings.
		body(dentist.get(baseB + "/odontogram")).get("teeth").forEach(t -> assertThat(t.get("surfaces").size()).isZero());
		dentist.get(baseB + "/odontogram/teeth/16/history").andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));
		// Unknown patient, and a patient without a record.
		dentist.get("/api/patients/" + UUID.randomUUID() + "/clinical-record/odontogram")
				.andExpect(status().isNotFound());
		String noRecord = createPatient();
		dentist.get("/api/patients/" + noRecord + "/clinical-record/odontogram").andExpect(status().isNotFound());
		assertThat(recordB).isNotNull();
	}

	@Test
	void databaseRejectsUpdateAndDeleteOfFindings() throws Exception {
		Scenario s = scenario();
		String id = finding(s, 16, "O", "CARIES");
		assertThatThrownBy(() -> jdbc.sql("UPDATE tooth_finding SET notes = 'x' WHERE id = :id")
				.param("id", UUID.fromString(id)).update()).hasMessageContaining("append");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM tooth_finding WHERE id = :id")
				.param("id", UUID.fromString(id)).update()).hasMessageContaining("append");
	}

	@Test
	void auditRecordsIdsAndKindsButNeverClinicalText() throws Exception {
		Scenario s = scenario();
		String secret = "NOTA-CLINICA-" + uniqueToken();
		postFinding(s, 16, "O", "CARIES", secret).andExpect(status().isCreated());
		s.dentist().client().get(s.base() + "/odontogram").andExpect(status().isOk());
		s.dentist().client().get(s.base() + "/odontogram/teeth/16/history").andExpect(status().isOk());
		assertThat(auditCount("CLINICAL_ENTRY_CREATED", s.dentist().email())).isEqualTo(1);
		assertThat(auditCount("CLINICAL_RECORD_VIEWED", s.dentist().email())).isEqualTo(2);
		assertThat(auditDetailsContaining(secret)).isZero();
		assertThat(jdbc.sql("""
				SELECT CAST(details AS text) FROM audit_event
				WHERE event_type = 'CLINICAL_ENTRY_CREATED' AND actor_email = :e""").param("e", s.dentist().email())
				.query(String.class).single()).contains("FINDING").contains(s.patientId());
	}
}
