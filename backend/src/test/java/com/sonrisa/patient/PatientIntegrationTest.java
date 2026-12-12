package com.sonrisa.patient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import com.sonrisa.support.ApiClient;

class PatientIntegrationTest extends PatientTestSupport {

	private static final String DUPLICATE_MESSAGE = "Ya existe un paciente con ese documento. "
			+ "Registre una justificación para crear una excepción.";

	// ---- authorization matrix ---------------------------------------------------------------------

	@Test
	void anonymousIs401OnEveryEndpoint() throws Exception {
		ApiClient anonymous = client().primeCsrf();
		String id = randomId();
		anonymous.get("/api/patients").andExpect(status().isUnauthorized());
		anonymous.get("/api/patients/document-types").andExpect(status().isUnauthorized());
		anonymous.get("/api/patients/duplicates").andExpect(status().isUnauthorized());
		anonymous.get("/api/patients/" + id).andExpect(status().isUnauthorized());
		anonymous.post("/api/patients", patient()).andExpect(status().isUnauthorized());
		anonymous.put("/api/patients/" + id, patient()).andExpect(status().isUnauthorized());
		anonymous.post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isUnauthorized());
		anonymous.post("/api/patients/" + id + "/reactivate", null).andExpect(status().isUnauthorized());
		anonymous.get("/api/patients/" + id + "/representatives").andExpect(status().isUnauthorized());
		anonymous.post("/api/patients/" + id + "/representatives", representative())
				.andExpect(status().isUnauthorized());
		anonymous.get("/api/patients/" + id + "/privacy-consents").andExpect(status().isUnauthorized());
		anonymous.get("/api/patients/" + id + "/communication-preferences").andExpect(status().isUnauthorized());
	}

	@Test
	void roleWithoutPermissionsGets403OnEveryEndpoint() throws Exception {
		String id = createPatient(assistant());
		ApiClient nobody = withoutPermissions();
		nobody.get("/api/patients").andExpect(status().isForbidden());
		nobody.get("/api/patients/document-types").andExpect(status().isForbidden());
		nobody.get("/api/patients/duplicates").andExpect(status().isForbidden());
		nobody.get("/api/patients/" + id).andExpect(status().isForbidden());
		nobody.post("/api/patients", patient()).andExpect(status().isForbidden());
		nobody.put("/api/patients/" + id, patient()).andExpect(status().isForbidden());
		nobody.post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isForbidden());
		nobody.post("/api/patients/" + id + "/reactivate", null).andExpect(status().isForbidden());
		nobody.get("/api/patients/" + id + "/representatives").andExpect(status().isForbidden());
		nobody.post("/api/patients/" + id + "/representatives", representative()).andExpect(status().isForbidden());
	}

	@Test
	void dentistCanReadButNotWritePatients() throws Exception {
		String id = createPatient(assistant());
		ApiClient dentist = dentist();
		dentist.get("/api/patients").andExpect(status().isOk());
		dentist.get("/api/patients/document-types").andExpect(status().isOk());
		dentist.get("/api/patients/duplicates").andExpect(status().isOk());
		dentist.get("/api/patients/" + id).andExpect(status().isOk());
		dentist.get("/api/patients/" + id + "/representatives").andExpect(status().isOk());
		dentist.post("/api/patients", patient()).andExpect(status().isForbidden());
		dentist.put("/api/patients/" + id, patient()).andExpect(status().isForbidden());
		dentist.post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isForbidden());
		dentist.post("/api/patients/" + id + "/representatives", representative()).andExpect(status().isForbidden());
		assertThat(jdbc.sql("SELECT status FROM patient WHERE id = :id").param("id", java.util.UUID.fromString(id))
				.query(String.class).single()).isEqualTo("ACTIVE");
	}

	@Test
	void assistantWritesButCannotDeactivateOrReactivate() throws Exception {
		ApiClient assistant = assistant();
		String id = createPatient(assistant);
		assistant.put("/api/patients/" + id, patient("phone", "300 999 8888")).andExpect(status().isOk());
		assistant.post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isForbidden());
		admin().post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isOk());
		assistant.post("/api/patients/" + id + "/reactivate", null).andExpect(status().isForbidden());
	}

	// ---- create / get -----------------------------------------------------------------------------

	@Test
	void documentTypesAreSeeded() throws Exception {
		dentist().get("/api/patients/document-types").andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(8)))
				.andExpect(jsonPath("$[?(@.code=='CC')].name").value("Cédula de ciudadanía"));
	}

	@Test
	void createNormalizesDocumentAuditsAndDoesNotLeakPersonalDataToAudit() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient assistant = loggedIn(email);
		String number = "98.765.43" + (int) (Math.random() * 9);
		String norm = number.replace(".", "");
		String id = idOf(assistant.post("/api/patients", patient("documentNumber", number, "firstName", "Zacarías",
				"lastName", "Núñez Prueba", "email", "zacarias.prueba@example.test", "phone", "301 555 0199",
				"address", "Calle de prueba 1", "sex", "MASCULINO"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.documentNumber").value(number))
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.minor").value(false))
				.andExpect(jsonPath("$.needsRepresentative").value(false))
				.andExpect(jsonPath("$.age").value(expectedAge())));
		assertThat(jdbc.sql("SELECT document_number_norm FROM patient WHERE id = :id")
				.param("id", java.util.UUID.fromString(id)).query(String.class).single()).isEqualTo(norm);

		ApiClient admin = loggedIn(createUser("ADMIN"));
		admin.get("/api/patients/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.firstName").value("Zacarías"));
		dentist().get("/api/patients/" + id).andExpect(status().isOk());

		assertThat(auditCount("PATIENT_CREATED", email)).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'PATIENT_VIEWED' "
				+ "AND details->>'patientId' = :id").param("id", id).query(Long.class).single()).isEqualTo(2);
		String allDetails = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event "
				+ "WHERE details->>'patientId' = :id").param("id", id).query(String.class).single();
		assertThat(allDetails).contains(id).doesNotContain("Zacar", "Núñez", "Nunez", norm, number, "301 555 0199",
				"3015550199", "zacarias.prueba", "Calle de prueba");
	}

	@Test
	void listReturnsFullPatientOnGetAndSummaryOnList() throws Exception {
		ApiClient assistant = assistant();
		String last = lastName(unique());
		String id = createPatient(assistant, "lastName", last, "secondaryPhone", "300 222 3333", "city", "Ciudad de prueba");
		assistant.get("/api/patients/" + id).andExpect(jsonPath("$.secondaryPhone").value("300 222 3333"))
				.andExpect(jsonPath("$.city").value("Ciudad de prueba"))
				.andExpect(jsonPath("$.deactivatedAt").doesNotExist());
		assistant.get("/api/patients?q=" + last).andExpect(status().isOk())
				.andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].id").value(id))
				.andExpect(jsonPath("$.items[0].secondaryPhone").doesNotExist())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.page").value(0));
	}

	@Test
	void validationRejectsBadInput() throws Exception {
		ApiClient assistant = assistant();
		String today = LocalDate.now(CLINIC_ZONE).plusDays(2).toString();
		assistant.post("/api/patients", "{}").andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("documentType", null)).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("documentNumber", null)).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("firstName", " ")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0]").value("firstName: Los nombres son obligatorios."));
		assistant.post("/api/patients", patient("lastName", null)).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("birthDate", null)).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("birthDate", today)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("La fecha de nacimiento no puede ser futura."));
		assistant.post("/api/patients", patient("birthDate", "1800-01-01")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("La fecha de nacimiento no es válida."));
		assistant.post("/api/patients", patient("birthDate", "no-es-fecha")).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("phone", null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("Indique al menos un teléfono o un correo electrónico."));
		assistant.post("/api/patients", patient("phone", null, "email", "correo@example.test"))
				.andExpect(status().isCreated());
		assistant.post("/api/patients", patient("documentType", "XX")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("El tipo de documento no es válido."));
		assistant.post("/api/patients", patient("sex", "Z")).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("email", "no-es-correo")).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("phone", "abc")).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("documentNumber", "12$34")).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("documentNumber", "..--")).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("firstName", "x".repeat(101))).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("firstName", "Ana\0")).andExpect(status().isBadRequest());
		assistant.post("/api/patients", patient("duplicateJustification", "corta"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void unknownPatientIs404() throws Exception {
		ApiClient admin = admin();
		String id = randomId();
		admin.get("/api/patients/" + id).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.detail").value("El paciente no existe."));
		admin.put("/api/patients/" + id, patient()).andExpect(status().isNotFound());
		admin.post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isNotFound());
		admin.post("/api/patients/" + id + "/reactivate", null).andExpect(status().isNotFound());
		admin.get("/api/patients/no-es-uuid").andExpect(status().isBadRequest());
	}

	// ---- duplicates (CA-01) -----------------------------------------------------------------------

	@Test
	void duplicateDocumentNeedsJustificationAndIsStoredWhenGiven() throws Exception {
		ApiClient assistant = assistant();
		String number = doc();
		String first = createPatient(assistant, "documentNumber", number);
		assistant.post("/api/patients", patient("documentNumber", number)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(DUPLICATE_MESSAGE));
		// Same document written differently (spaces, dots, hyphens, lower case) is the same document.
		String variant = number.substring(0, 3) + "." + number.substring(3, 6) + "-" + number.substring(6);
		assistant.post("/api/patients", patient("documentNumber", variant)).andExpect(status().isConflict());
		// A different document type with the same number is another document.
		assistant.post("/api/patients", patient("documentNumber", number, "documentType", "CE"))
				.andExpect(status().isCreated());

		String second = idOf(assistant.post("/api/patients", patient("documentNumber", variant,
				"duplicateJustification", "Gemelos con el mismo documento de prueba"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.duplicateJustification").value("Gemelos con el mismo documento de prueba")));
		assertThat(second).isNotEqualTo(first);
		// The exception does not open the door again: a third patient still needs its own justification.
		assistant.post("/api/patients", patient("documentNumber", number)).andExpect(status().isConflict());
		assertThat(jdbc.sql("SELECT count(*) FROM patient WHERE document_type = 'CC' AND document_number_norm = :n")
				.param("n", number).query(Long.class).single()).isEqualTo(2);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'PATIENT_CREATED' "
				+ "AND details->>'patientId' = :id AND details->>'duplicateException' = 'true'")
				.param("id", second).query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void justificationIsNotStoredWhenThereIsNoDuplicate() throws Exception {
		ApiClient assistant = assistant();
		String id = idOf(assistant.post("/api/patients", patient("duplicateJustification",
				"Justificación innecesaria de prueba")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.duplicateJustification").doesNotExist()));
		assertThat(id).isNotBlank();
	}

	@Test
	void databaseRejectsAnUnjustifiedDuplicateEvenIfTheApplicationDoesNot() throws Exception {
		String number = doc();
		createPatient(assistant(), "documentNumber", number);
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name,
				       name_key, search_text, birth_date, phone)
				VALUES (:id, 'CC', :n, :n, 'A', 'B', 'a|b', 'a b', DATE '1990-01-01', '3000000000')""")
				.param("id", java.util.UUID.randomUUID()).param("n", number).update())
				.isInstanceOf(DataAccessException.class);
	}

	@Test
	void duplicatesEndpointFindsByDocumentAndByNameAndBirthDate() throws Exception {
		ApiClient assistant = assistant();
		String number = doc();
		String last = lastName(unique());
		String byDoc = createPatient(assistant, "documentNumber", number, "lastName", last, "firstName", "María José");
		String byName = createPatient(assistant, "lastName", last, "firstName", "MARIA JOSE");
		ApiClient dentist = dentist();
		dentist.get("/api/patients/duplicates?documentType=CC&documentNumber=" + number.substring(0, 3) + "." + number.substring(3))
				.andExpect(status().isOk()).andExpect(jsonPath("$.matches", hasSize(1)))
				.andExpect(jsonPath("$.matches[0].reason").value("DOCUMENT"))
				.andExpect(jsonPath("$.matches[0].patient.id").value(byDoc));
		dentist.get("/api/patients/duplicates?firstName=maría josé&lastName=" + last.toUpperCase() + "&birthDate=1990-05-10")
				.andExpect(jsonPath("$.matches", hasSize(2)))
				.andExpect(jsonPath("$.matches[0].reason").value("NAME_BIRTHDATE"));
		// A patient matching by both is reported once, as DOCUMENT.
		dentist.get("/api/patients/duplicates?documentType=CC&documentNumber=" + number + "&firstName=Maria Jose&lastName="
				+ last + "&birthDate=1990-05-10")
				.andExpect(jsonPath("$.matches", hasSize(2)))
				.andExpect(jsonPath("$.matches[?(@.patient.id=='" + byDoc + "')].reason").value("DOCUMENT"))
				.andExpect(jsonPath("$.matches[?(@.patient.id=='" + byName + "')].reason").value("NAME_BIRTHDATE"));
		dentist.get("/api/patients/duplicates?firstName=Maria&lastName=" + last + "&birthDate=1991-01-01")
				.andExpect(jsonPath("$.matches", hasSize(0)));
		dentist.get("/api/patients/duplicates").andExpect(jsonPath("$.matches", hasSize(0)));
	}

	// ---- update -----------------------------------------------------------------------------------

	@Test
	void updateAuditsChangedFieldNamesOnlyAndRevalidatesDocument() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient assistant = loggedIn(email);
		String numberA = doc();
		String numberB = doc();
		String a = createPatient(assistant, "documentNumber", numberA);
		createPatient(assistant, "documentNumber", numberB);

		assistant.put("/api/patients/" + a, patient("documentNumber", numberA, "phone", "310 777 6666"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("310 777 6666"));
		String details = jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'PATIENT_UPDATED' "
				+ "AND details->>'patientId' = :id").param("id", a).query(String.class).single();
		assertThat(details).contains("phone").doesNotContain("310 777 6666", "3107776666");
		// Same data again: nothing changed, nothing audited.
		assistant.put("/api/patients/" + a, patient("documentNumber", numberA, "phone", "310 777 6666"))
				.andExpect(status().isOk());
		assertThat(auditCount("PATIENT_UPDATED", email)).isEqualTo(1);

		// Moving A onto B's document is a duplicate: it needs a justification.
		assistant.put("/api/patients/" + a, patient("documentNumber", numberB)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(DUPLICATE_MESSAGE));
		assistant.put("/api/patients/" + a, patient("documentNumber", numberB, "duplicateJustification",
				"Registro duplicado conocido de prueba")).andExpect(status().isOk())
				.andExpect(jsonPath("$.duplicateJustification").value("Registro duplicado conocido de prueba"));
		// The exception is kept when other data is edited without repeating it...
		assistant.put("/api/patients/" + a, patient("documentNumber", numberB, "city", "Otra ciudad"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.duplicateJustification").value("Registro duplicado conocido de prueba"));
		// ...and released when the document stops being a duplicate.
		assistant.put("/api/patients/" + a, patient("documentNumber", doc())).andExpect(status().isOk())
				.andExpect(jsonPath("$.duplicateJustification").doesNotExist());
		assistant.put("/api/patients/" + a, patient("firstName", null)).andExpect(status().isBadRequest());
	}

	// ---- search -----------------------------------------------------------------------------------

	@Test
	void searchIsAccentAndCaseInsensitiveAndMatchesDocuments() throws Exception {
		ApiClient assistant = assistant();
		String tag = unique();
		String number = doc();
		String id = createPatient(assistant, "firstName", "Zacarías", "lastName", "Núñez" + tag,
				"documentNumber", number);
		createPatient(assistant, "firstName", "Otra", "lastName", "Persona" + tag);
		ApiClient dentist = dentist();
		for (String q : new String[] { "nunez" + tag, "NÚÑEZ" + tag, "zacarias nunez" + tag, "zacarías núñez" + tag,
				"  ZACARIAS   NUNEZ" + tag + " " }) {
			dentist.get("/api/patients?q=" + q)
					.andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
					.andExpect(jsonPath("$.items[0].id").value(id));
		}
		dentist.get("/api/patients?q=" + number).andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].id").value(id));
		dentist.get("/api/patients?q=" + number.substring(0, 3) + "." + number.substring(3, 6) + "-" + number.substring(6))
				.andExpect(jsonPath("$.items[0].id").value(id));
		dentist.get("/api/patients?q=" + number.substring(2, 7)).andExpect(jsonPath("$.items[?(@.id=='" + id + "')]").exists());
		// Every token must match.
		dentist.get("/api/patients?q=zacarias persona" + tag).andExpect(jsonPath("$.items", hasSize(0)));
		// LIKE wildcards are literal.
		dentist.get("/api/patients?q=" + "%" + tag)
				.andExpect(jsonPath("$.items", hasSize(0)));
		dentist.get("/api/patients?q=" + "_" + tag)
				.andExpect(jsonPath("$.items", hasSize(0)));
	}

	@Test
	void listFiltersByStatusPaginatesAndOrdersBySurname() throws Exception {
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String tag = unique();
		String c = createPatient(assistant, "lastName", "C" + tag, "firstName", "Ana");
		String a = createPatient(assistant, "lastName", "A" + tag, "firstName", "Beto");
		String b = createPatient(assistant, "lastName", "B" + tag, "firstName", "Carla");
		admin.post("/api/patients/" + b + "/deactivate", "{\"reason\":\"Motivo de prueba\"}").andExpect(status().isOk());

		assistant.get("/api/patients?q=" + tag).andExpect(jsonPath("$.items", hasSize(2)))
				.andExpect(jsonPath("$.items[0].id").value(a)).andExpect(jsonPath("$.items[1].id").value(c));
		assistant.get("/api/patients?q=" + tag + "&status=ACTIVE").andExpect(jsonPath("$.totalElements").value(2));
		assistant.get("/api/patients?q=" + tag + "&status=INACTIVE").andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].id").value(b)).andExpect(jsonPath("$.items[0].status").value("INACTIVE"));
		assistant.get("/api/patients?q=" + tag + "&status=ALL").andExpect(jsonPath("$.totalElements").value(3))
				.andExpect(jsonPath("$.items[1].id").value(b));
		assistant.get("/api/patients?q=" + tag + "&status=ALL&size=2&page=1").andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].id").value(c)).andExpect(jsonPath("$.totalPages").value(2))
				.andExpect(jsonPath("$.size").value(2)).andExpect(jsonPath("$.page").value(1));
		assistant.get("/api/patients?size=51").andExpect(status().isBadRequest());
		assistant.get("/api/patients?size=0").andExpect(status().isBadRequest());
		assistant.get("/api/patients?page=-1").andExpect(status().isBadRequest());
		assistant.get("/api/patients?status=OTHER").andExpect(status().isBadRequest());
		assistant.get("/api/patients?size=50").andExpect(status().isOk());
	}

	// ---- deactivate / reactivate -------------------------------------------------------------------

	@Test
	void deactivateAndReactivateKeepTheRecordAndAreAudited() throws Exception {
		String adminEmail = createUser("ADMIN");
		ApiClient admin = loggedIn(adminEmail);
		String id = createPatient(assistant());
		admin.post("/api/patients/" + id + "/deactivate", "{\"reason\":\"abc\"}").andExpect(status().isBadRequest());
		admin.post("/api/patients/" + id + "/deactivate", "{}").andExpect(status().isBadRequest());
		admin.post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Traslado de prueba\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"))
				.andExpect(jsonPath("$.deactivationReason").value("Traslado de prueba"))
				.andExpect(jsonPath("$.deactivatedAt").exists());
		admin.post("/api/patients/" + id + "/deactivate", "{\"reason\":\"Traslado de prueba\"}")
				.andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("El paciente ya está inactivo."));
		admin.get("/api/patients/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
		admin.post("/api/patients/" + id + "/reactivate", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ACTIVE")).andExpect(jsonPath("$.deactivatedAt").doesNotExist())
				.andExpect(jsonPath("$.deactivationReason").doesNotExist());
		admin.post("/api/patients/" + id + "/reactivate", null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("El paciente ya está activo."));
		assertThat(auditCount("PATIENT_DEACTIVATED", adminEmail)).isEqualTo(1);
		assertThat(auditCount("PATIENT_REACTIVATED", adminEmail)).isEqualTo(1);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE actor_email = :e")
				.param("e", adminEmail).query(String.class).single();
		assertThat(details).doesNotContain("Traslado de prueba");
		assertThat(jdbc.sql("SELECT count(*) FROM patient WHERE id = :id").param("id", java.util.UUID.fromString(id))
				.query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void databaseNeverAllowsDeletingPatients() throws Exception {
		String id = createPatient(assistant());
		// The runtime role has no DELETE grant when roles are separated; the referenced rows also block it.
		createRepresentativeFor(id);
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM patient WHERE id = :id").param("id", java.util.UUID.fromString(id))
				.update()).isInstanceOf(DataAccessException.class);
	}

	private void createRepresentativeFor(String patientId) throws Exception {
		assistant().post("/api/patients/" + patientId + "/representatives", representative()).andExpect(status().isCreated());
	}

	/** Age of the synthetic default birth date (1990-05-10) in the clinic zone. */
	private static int expectedAge() {
		return java.time.Period.between(LocalDate.of(1990, 5, 10), LocalDate.now(java.time.ZoneId.of("America/Bogota")))
				.getYears();
	}
}
