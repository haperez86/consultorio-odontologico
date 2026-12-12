package com.sonrisa.patient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.sonrisa.patient.application.PatientBrief;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.support.ApiClient;

class RepresentativeIntegrationTest extends PatientTestSupport {

	@Autowired
	private PatientService patients;

	private String minorBirthDate() {
		return LocalDate.now(CLINIC_ZONE).minusYears(8).toString();
	}

	@Test
	void minorNeedsRepresentativeUntilOneIsInForce() throws Exception {
		ApiClient assistant = assistant();
		long before = patients.countMinorsWithoutRepresentative();
		String id = createPatient(assistant, "birthDate", minorBirthDate());
		assistant.get("/api/patients/" + id).andExpect(jsonPath("$.minor").value(true))
				.andExpect(jsonPath("$.age").value(8)).andExpect(jsonPath("$.needsRepresentative").value(true));
		assertThat(patients.countMinorsWithoutRepresentative()).isEqualTo(before + 1);

		String rid = idOf(assistant.post("/api/patients/" + id + "/representatives", representative())
				.andExpect(status().isCreated()).andExpect(jsonPath("$.active").value(true))
				.andExpect(jsonPath("$.patientId").value(id)).andExpect(jsonPath("$.relationship").value("Madre"))
				.andExpect(jsonPath("$.validFrom").value(LocalDate.now(java.time.ZoneId.of("America/Bogota")).toString())));
		assistant.get("/api/patients/" + id).andExpect(jsonPath("$.needsRepresentative").value(false));
		assertThat(patients.countMinorsWithoutRepresentative()).isEqualTo(before);

		assistant.post("/api/patients/" + id + "/representatives/" + rid + "/deactivate", null)
				.andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
		assistant.get("/api/patients/" + id).andExpect(jsonPath("$.needsRepresentative").value(true));
		assistant.post("/api/patients/" + id + "/representatives/" + rid + "/activate", null)
				.andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
		assistant.get("/api/patients/" + id).andExpect(jsonPath("$.needsRepresentative").value(false));
		// A representative whose validity ended is not in force.
		assistant.put("/api/patients/" + id + "/representatives/" + rid, representative("validFrom", "2020-01-01",
				"validUntil", "2020-12-31")).andExpect(status().isOk())
				.andExpect(jsonPath("$.validUntil").value("2020-12-31"));
		assistant.get("/api/patients/" + id).andExpect(jsonPath("$.needsRepresentative").value(true));
		// Inactive patients are not counted.
		admin().post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Motivo de prueba\"}").andExpect(status().isOk());
		assertThat(patients.countMinorsWithoutRepresentative()).isEqualTo(before);
	}

	@Test
	void adultsNeverNeedARepresentative() throws Exception {
		ApiClient assistant = assistant();
		String id = createPatient(assistant, "birthDate", LocalDate.now(CLINIC_ZONE).minusYears(18).toString());
		assistant.get("/api/patients/" + id).andExpect(jsonPath("$.minor").value(false))
				.andExpect(jsonPath("$.age").value(18)).andExpect(jsonPath("$.needsRepresentative").value(false));
		String minor = createPatient(assistant, "birthDate", LocalDate.now(CLINIC_ZONE).minusYears(18).plusDays(1).toString());
		assistant.get("/api/patients/" + minor).andExpect(jsonPath("$.minor").value(true))
				.andExpect(jsonPath("$.age").value(17));
	}

	@Test
	void representativeCrudValidationAndAudit() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient assistant = loggedIn(email);
		String id = createPatient(assistant);
		String base = "/api/patients/" + id + "/representatives";
		assistant.get(base).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
		String rid = idOf(assistant.post(base, representative("fullName", "Representante Sintético", "documentNumber", "55.444.333"))
				.andExpect(status().isCreated()));
		assistant.get(base).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].id").value(rid));
		assistant.put(base + "/" + rid, representative("relationship", "Tutor legal"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.relationship").value("Tutor legal"));

		assistant.post(base, "{}").andExpect(status().isBadRequest());
		assistant.post(base, representative("fullName", null)).andExpect(status().isBadRequest());
		assistant.post(base, representative("relationship", null)).andExpect(status().isBadRequest());
		assistant.post(base, representative("documentNumber", null)).andExpect(status().isBadRequest());
		assistant.post(base, representative("phone", null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("Indique al menos un teléfono o un correo electrónico."));
		assistant.post(base, representative("documentType", "XX")).andExpect(status().isBadRequest());
		assistant.post(base, representative("relationship", "x".repeat(61))).andExpect(status().isBadRequest());
		assistant.post(base, representative("validFrom", "2026-05-02", "validUntil", "2026-05-01"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("La vigencia final no puede ser anterior a la vigencia inicial."));
		assistant.post(base, representative("phone", null, "email", "rep@example.test")).andExpect(status().isCreated());

		String random = randomId();
		assistant.get("/api/patients/" + random + "/representatives").andExpect(status().isNotFound());
		assistant.post("/api/patients/" + random + "/representatives", representative()).andExpect(status().isNotFound());
		assistant.put(base + "/" + random, representative()).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.detail").value("El representante no existe."));
		assistant.post(base + "/" + random + "/deactivate", null).andExpect(status().isNotFound());
		// A representative of another patient is not reachable through this patient.
		String other = createPatient(assistant);
		assistant.put("/api/patients/" + other + "/representatives/" + rid, representative()).andExpect(status().isNotFound());

		assertThat(auditCount("REPRESENTATIVE_CHANGED", email)).isEqualTo(3);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event "
				+ "WHERE event_type = 'REPRESENTATIVE_CHANGED' AND actor_email = :e").param("e", email)
				.query(String.class).single();
		assertThat(details).doesNotContain("Sintético", "55.444.333", "55444333", "300 111 2222", "rep@example.test",
				"Tutor legal");
	}

	@Test
	void representativePermissions() throws Exception {
		String id = createPatient(assistant());
		String base = "/api/patients/" + id + "/representatives";
		String rid = idOf(assistant().post(base, representative()).andExpect(status().isCreated()));
		ApiClient dentist = dentist();
		dentist.get(base).andExpect(status().isOk());
		dentist.post(base, representative()).andExpect(status().isForbidden());
		dentist.put(base + "/" + rid, representative()).andExpect(status().isForbidden());
		dentist.post(base + "/" + rid + "/deactivate", null).andExpect(status().isForbidden());
		dentist.post(base + "/" + rid + "/activate", null).andExpect(status().isForbidden());
		admin().post(base, representative()).andExpect(status().isCreated());
	}

	@Test
	void publicApiBriefsAndRequireActive() throws Exception {
		ApiClient assistant = assistant();
		String a = createPatient(assistant, "firstName", "Ana", "lastName", "Uno");
		String b = createPatient(assistant, "firstName", "Beto", "lastName", "Dos");
		admin().post("/api/patients/" + b + "/deactivate", "{\"reason\":\"Motivo de prueba\"}").andExpect(status().isOk());
		UUID unknown = UUID.randomUUID();
		var briefs = patients.briefs(java.util.List.of(UUID.fromString(a), UUID.fromString(b), unknown));
		assertThat(briefs).hasSize(2);
		assertThat(briefs.get(UUID.fromString(a))).isEqualTo(new PatientBrief(UUID.fromString(a), "Ana", "Uno", true));
		assertThat(briefs.get(UUID.fromString(b)).active()).isFalse();
		assertThat(patients.briefs(java.util.List.of())).isEmpty();
		assertThat(patients.requireActive(UUID.fromString(a)).firstName()).isEqualTo("Ana");
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> patients.requireActive(UUID.fromString(b)))
				.hasMessage("El paciente está inactivo.");
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> patients.requireActive(unknown))
				.hasMessage("El paciente no existe.");
	}
}
