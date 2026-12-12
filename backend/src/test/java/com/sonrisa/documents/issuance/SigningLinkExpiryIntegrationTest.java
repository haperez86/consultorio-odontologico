package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.JsonNode;

/** A link lives for a configured time; with a very short one the expiry path can be observed for real. */
@TestPropertySource(properties = "sonrisa.documents.signing-link-ttl-seconds=2")
class SigningLinkExpiryIntegrationTest extends DocumentTestSupport {

	@Test
	void anExpiredLinkIsGoneAndNothingIsSigned() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "EXP_LINK", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		JsonNode doc = issued(dentist, patient(LocalDate.now().minusYears(35)), template, participants(patientParticipant()));
		String id = doc.get("id").asString();
		String participant = participantId(doc, "PATIENT");
		JsonNode link = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/participants/" + participant + "/signing-link", "{}")
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		String auth = "{\"token\":\"" + link.get("token").asString() + "\",\"otp\":\"" + link.get("otp").asString() + "\"}";
		String sign = "{\"token\":\"" + link.get("token").asString() + "\",\"otp\":\"" + link.get("otp").asString() + "\",\"signature\":{\"readComplete\":true,"
				+ "\"acceptedStatements\":[\"READ_COMPLETE\",\"EXPRESS_ACCEPTANCE\"],\"decisions\":" + AUTHORIZE_PHOTOS + "}}";

		Thread.sleep(2500);
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/document").contentType(MediaType.APPLICATION_JSON).content(auth))
				.andExpect(status().isGone());
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/sign").contentType(MediaType.APPLICATION_JSON).content(sign))
				.andExpect(status().isGone());
		assertThat(jdbc.sql("SELECT status FROM signing_link WHERE participant_id = CAST(:p AS uuid)").param("p", participant).query(String.class).single())
				.isEqualTo("EXPIRED");
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Long.class).single()).isZero();
		assertThat(statusOf(id)).isEqualTo("ENVIADO");

		// Staff can send a new link for the same participant.
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + participant + "/signing-link", "{}").andExpect(status().isCreated());
	}
}
