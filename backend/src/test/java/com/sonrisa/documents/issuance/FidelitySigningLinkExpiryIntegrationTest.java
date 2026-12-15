package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.overlay.SignatureAreaTest;
import com.sonrisa.documents.templates.TemplateApiIntegrationTest;
import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/** Link expiry on the fidelity path (FID_ template): an expired link signs nothing and leaves no partial evidence. Synthetic data only. */
@TestPropertySource(properties = "sonrisa.documents.signing-link-ttl-seconds=2")
class FidelitySigningLinkExpiryIntegrationTest extends DocumentTestSupport {

	private String signBodyFor(JsonNode link, String stroke) {
		return "{\"token\":\"" + link.get("token").asString() + "\",\"otp\":\"" + link.get("otp").asString() + "\",\"signature\":{\"readComplete\":true,"
				+ "\"acceptedStatements\":[\"READ_COMPLETE\",\"EXPRESS_ACCEPTANCE\"],\"strokePng\":\"" + stroke + "\",\"decisions\":[]}}";
	}

	private String authBodyFor(JsonNode link) {
		return "{\"token\":\"" + link.get("token").asString() + "\",\"otp\":\"" + link.get("otp").asString() + "\"}";
	}

	private JsonNode newLink(Actor dentist, String id, String participant) throws Exception {
		return JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/participants/" + participant + "/signing-link", "{}")
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	@Test
	void anExpiredLinkOnTheFidelityPathSignsNothingAndANewLinkWorksWhileTheOldOneStaysInvalid() throws Exception {
		Actor dentist = actor("DENTIST");
		JsonNode created = upload(dentist, SyntheticFidelityConfig.PREFIX + "EXPIRY", TemplateApiIntegrationTest.syntheticDocx("", "DIENTE"));
		String templateId = created.get("templateId").asString();
		String base = "/api/document-templates/" + templateId + "/versions/" + created.get("version").get("id").asString();
		dentist.client().put(base + "/fields", FidelityPdfIntegrationTest.FIELDS).andExpect(status().isOk());
		dentist.client().put(base + "/signers", FidelityPdfIntegrationTest.SIGNERS).andExpect(status().isOk());
		dentist.client().post(base + "/submit", null).andExpect(status().isOk());
		dentist.client().post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());

		String id = createDocument(dentist, patient(LocalDate.now().minusYears(35)), templateId,
				participants(patientParticipant(), dentistParticipant(dentist.id())), 201).get("id").asString();
		JsonNode issued = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		approve(dentist, id);
		String participant = participantId(issued, "PATIENT");
		String stroke = Base64.getEncoder().encodeToString(SignatureAreaTest.stroke(Color.RED));
		String statusBefore = statusOf(id);

		// A link is created and left to expire.
		JsonNode oldLink = newLink(dentist, id, participant);
		String statusWithLink = statusOf(id);
		Thread.sleep(2500);

		// Opening and signing with it: 410 both times.
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/document").contentType(MediaType.APPLICATION_JSON).content(authBodyFor(oldLink)))
				.andExpect(status().isGone());
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/sign").contentType(MediaType.APPLICATION_JSON).content(signBodyFor(oldLink, stroke)))
				.andExpect(status().isGone());

		assertThat(jdbc.sql("SELECT status FROM signing_link WHERE participant_id = CAST(:p AS uuid)").param("p", participant).query(String.class).single())
				.isEqualTo("EXPIRED");
		// Nothing signed, no partial evidence, no signed PDF, and the document keeps its state and its issued PDF.
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence e JOIN document_participant p ON p.id = e.participant_id WHERE p.id = CAST(:p AS uuid)")
				.param("p", participant).query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT final_pdf_file_id IS NULL AND final_pdf_sha256 IS NULL FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", id)
				.query(Boolean.class).single()).isTrue();
		assertThat(jdbc.sql("SELECT unsigned_pdf_file_id IS NOT NULL FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", id).query(Boolean.class).single()).isTrue();
		assertThat(jdbc.sql("SELECT status FROM document_participant WHERE id = CAST(:p AS uuid)").param("p", participant).query(String.class).single()).isNotEqualTo("SIGNED");
		assertThat(statusOf(id)).isEqualTo(statusWithLink).isNotEqualTo("FIRMADO").isNotEqualTo("PARCIALMENTE_FIRMADO");
		assertThat(statusBefore).isNotEqualTo("FIRMADO");

		// Staff issues a new, authorised link: it opens and signs.
		JsonNode fresh = newLink(dentist, id, participant);
		assertThat(fresh.get("token").asString()).isNotEqualTo(oldLink.get("token").asString());
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/document").contentType(MediaType.APPLICATION_JSON).content(authBodyFor(fresh)))
				.andExpect(status().isOk());
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/sign").contentType(MediaType.APPLICATION_JSON).content(signBodyFor(fresh, stroke)))
				.andExpect(status().isOk());
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Long.class).single()).isEqualTo(1L);

		// The old link stays invalid: it cannot open nor sign again.
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/document").contentType(MediaType.APPLICATION_JSON).content(authBodyFor(oldLink)))
				.andExpect(status().is4xxClientError());
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/sign").contentType(MediaType.APPLICATION_JSON).content(signBodyFor(oldLink, stroke)))
				.andExpect(status().is4xxClientError());
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Long.class).single()).isEqualTo(1L);
	}
}
