package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.convention.TestBean;

import tools.jackson.databind.JsonNode;

/** 19:30 in Colombia: the server's UTC day is already tomorrow, the clinic's day is not. Synthetic data only. */
class ClinicDayAfterSevenPmTest extends DocumentTestSupport {

	/** 00:30 UTC of the real current day, which is 19:30 of the previous day in America/Bogota. */
	private static final Instant NOW = LocalDate.now(ZoneOffset.UTC).atStartOfDay().plusMinutes(30).toInstant(ZoneOffset.UTC);
	private static final LocalDate CLINIC_DAY = LocalDate.now(ZoneOffset.UTC).minusDays(1);

	@TestBean
	Clock clock;

	static Clock clock() {
		return Clock.fixed(NOW, ZoneOffset.UTC);
	}

	@Test
	void validityAndAgeFollowTheClinicsDay() throws Exception {
		Actor dentist = actor("DENTIST");
		JsonNode created = upload(dentist, "DAY_19H",
				com.sonrisa.documents.templates.TemplateApiIntegrationTest.syntheticDocx(signaturePlaces(SIGNERS_PATIENT_ONLY), "DIENTE"));
		String templateId = created.get("templateId").asString();
		String base = "/api/document-templates/" + templateId + "/versions/" + created.get("version").get("id").asString();
		dentist.client().put(base + "/fields", FIELDS_BASIC).andExpect(status().isOk());
		dentist.client().put(base + "/signers", SIGNERS_PATIENT_ONLY).andExpect(status().isOk());
		dentist.client().post(base + "/submit", null).andExpect(status().isOk());
		// A version valid through the clinic's today is still approvable and issuable.
		dentist.client().post(base + "/approve", "{\"signersConfirmed\":true,\"validUntil\":\"" + CLINIC_DAY + "\"}")
				.andExpect(status().isOk());

		UUID service = jdbc.sql("select id from service order by name limit 1").query(UUID.class).single();
		dentist.client().post("/api/document-rules",
				"{\"templateId\":\"" + templateId + "\",\"serviceId\":\"" + service + "\",\"level\":\"REQUIRED\"}")
				.andExpect(status().isCreated());
		// Turns eighteen tomorrow for the clinic: still a minor today.
		UUID patient = patient(CLINIC_DAY.plusDays(1).minusYears(18));
		String body = dentist.client().get("/api/document-rules/resolve?patientId=" + patient + "&serviceIds=" + service)
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		JsonNode set = JSON.readTree(body);

		assertThat(set.get("minor").asBoolean()).isTrue();
		for (JsonNode item : set.get("items")) {
			if (item.get("templateId").asString().equals(templateId)) {
				assertThat(item.get("issuable").asBoolean()).isTrue();
				return;
			}
		}
		throw new AssertionError("The template was not proposed: " + body);
	}
}
