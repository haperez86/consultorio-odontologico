package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;

/** Consent status of the services of an encounter: informs, never blocks. Synthetic data only. */
// Own schema: the services created here would change the catalog other test classes assert on.
@TestPropertySource(properties = "sonrisa.test.isolated-schema=ConsentStatus")
class ConsentStatusIntegrationTest extends DocumentTestSupport {

	@Test
	void reportsPendingThenSignedConsentServicesWithoutFormatAndUnlinkedProcedures() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID withConsent = service("Servicio con consentimiento");
		UUID withoutFormat = service("Servicio sin formato");
		String template = approvedTemplate(dentist, "CONSENT_STATUS", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		dentist.client().post("/api/document-rules", "{\"serviceId\":\"" + withConsent + "\",\"templateId\":\"" + template
				+ "\",\"level\":\"REQUIRED\"}").andExpect(status().isCreated());

		String record = "/api/patients/" + patient + "/clinical-record";
		dentist.client().post(record, "{}").andExpect(status().is2xxSuccessful());
		String plan = post(dentist, record + "/treatment-plans", "{\"title\":\"Plan sintetico\"}").get("id").asString();
		String first = item(dentist, record, plan, withConsent);
		String second = item(dentist, record, plan, withoutFormat);
		String encounter = post(dentist, record + "/encounters", "{\"reason\":\"Control\"}").get("id").asString();
		String base = record + "/encounters/" + encounter;
		for (String body : new String[] { "{\"description\":\"A\",\"treatmentItemId\":\"" + first + "\"}",
				"{\"description\":\"B\",\"treatmentItemId\":\"" + second + "\"}", "{\"description\":\"C\"}" }) {
			dentist.client().post(base + "/procedures", body).andExpect(status().isCreated());
		}
		String url = "/api/patients/" + patient + "/encounters/" + encounter + "/consent-status";

		JsonNode before = get(dentist, url);
		assertThat(state(before, withConsent)).isEqualTo("PENDING");
		assertThat(state(before, withoutFormat)).isEqualTo("NO_FORMAT");
		assertThat(before.get("unlinkedProcedures").asBoolean()).isTrue();

		// Informative only: the encounter closes with the consent still pending.
		int version = get(dentist, base).get("version").asInt();
		dentist.client().put(base, "{\"reason\":\"Control\",\"findings\":\"Sin novedad\",\"version\":" + version + "}")
				.andExpect(status().isOk());
		dentist.client().post(base + "/close", "{\"version\":" + get(dentist, base).get("version").asInt() + "}")
				.andExpect(status().isOk());

		JsonNode doc = issued(dentist, patient, template, participants(patientParticipant()));
		dentist.client().post("/api/patient-documents/" + doc.get("id").asString() + "/participants/"
				+ participantId(doc, "PATIENT") + "/sign", signBody(true, stroke(), AUTHORIZE_PHOTOS)).andExpect(status().isOk());

		assertThat(state(get(dentist, url), withConsent)).isEqualTo("SIGNED");

		// Same permission as reading the encounter; another patient's encounter is not found.
		actor("ASSISTANT").client().get(url).andExpect(status().isForbidden());
		UUID other = patient(LocalDate.now().minusYears(40));
		dentist.client().post("/api/patients/" + other + "/clinical-record", "{}").andExpect(status().is2xxSuccessful());
		dentist.client().get("/api/patients/" + other + "/encounters/" + encounter + "/consent-status")
				.andExpect(status().isNotFound());
	}

	@Test
	void offersTheAppointmentInAttentionAndCountsItsServiceForTheConsentNotice() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID other = patient(LocalDate.now().minusYears(40));
		UUID booked = service("Servicio de la cita");
		UUID attending = appointment(dentist, patient, booked, "EN_ATENCION", "2031-01-10T14:00:00Z");
		appointment(dentist, patient, booked, "CONFIRMADA", "2031-01-10T16:00:00Z");
		UUID foreign = appointment(dentist, other, booked, "EN_ATENCION", "2031-01-10T18:00:00Z");
		String record = "/api/patients/" + patient + "/clinical-record";
		dentist.client().post(record, "{}").andExpect(status().is2xxSuccessful());

		JsonNode options = get(dentist, record + "/encounters/appointment-options");
		assertThat(options.size()).isEqualTo(1);
		assertThat(options.get(0).get("id").asString()).isEqualTo(attending.toString());
		assertThat(options.get(0).get("serviceName").asString()).isEqualTo("Servicio de la cita");
		actor("ASSISTANT").client().get(record + "/encounters/appointment-options").andExpect(status().isForbidden());

		dentist.client().post(record + "/encounters", "{\"reason\":\"Control\",\"appointmentId\":\"" + foreign + "\"}")
				.andExpect(status().isNotFound());
		String encounter = post(dentist, record + "/encounters",
				"{\"reason\":\"Control\",\"appointmentId\":\"" + attending + "\"}").get("id").asString();
		assertThat(state(get(dentist, "/api/patients/" + patient + "/encounters/" + encounter + "/consent-status"), booked))
				.isEqualTo("NO_FORMAT");
		assertThat(get(dentist, record + "/encounters/appointment-options").size()).isZero();
	}

	private UUID appointment(Actor who, UUID patient, UUID service, String state, String start) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO appointment (id, patient_id, service_id, starts_at, ends_at, status, created_by)
				VALUES (:id, :p, :s, CAST(:t AS timestamptz), CAST(:t AS timestamptz) + interval '30 minutes', :st,
				        (SELECT id FROM app_user ORDER BY created_at LIMIT 1))""")
				.param("id", id).param("p", patient).param("s", service).param("t", start).param("st", state).update();
		return id;
	}

	private UUID service(String name) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO service (id, name, name_key) VALUES (:id, :n, :k)").param("id", id).param("n", name)
				.param("k", name.toLowerCase()).update();
		return id;
	}

	private String item(Actor dentist, String record, String plan, UUID service) throws Exception {
		JsonNode response = post(dentist, record + "/treatment-plans/" + plan + "/items",
				"{\"description\":\"Item\",\"serviceId\":\"" + service + "\"}");
		JsonNode items = response.get("items");
		return items == null ? response.get("id").asString() : items.get(items.size() - 1).get("id").asString();
	}

	private JsonNode post(Actor who, String url, String body) throws Exception {
		return JSON.readTree(who.client().post(url, body).andExpect(status().is2xxSuccessful()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}

	private JsonNode get(Actor who, String url) throws Exception {
		return JSON.readTree(who.client().get(url).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}

	private static String state(JsonNode check, UUID service) {
		for (JsonNode s : check.get("services")) {
			if (s.get("serviceId").asString().equals(service.toString())) {
				return s.get("state").asString();
			}
		}
		return "ABSENT";
	}
}
