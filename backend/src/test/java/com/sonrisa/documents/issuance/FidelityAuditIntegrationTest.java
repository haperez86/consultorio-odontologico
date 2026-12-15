package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.overlay.SignatureAreaTest;
import com.sonrisa.documents.templates.TemplateApiIntegrationTest;
import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/** The whole life of a fidelity document leaves a trail, and the trail never holds secrets or content. Synthetic data only. */
class FidelityAuditIntegrationTest extends DocumentTestSupport {

	private long count(String sql, String p1, String p2) {
		return jdbc.sql(sql).param("a", p1).param("b", p2).query(Long.class).single();
	}

	@Test
	void everyStepIsAuditedAndNothingSecretOrClinicalIsRecorded() throws Exception {
		Actor dentist = actor("DENTIST");
		byte[] docx = TemplateApiIntegrationTest.syntheticDocx("", "DIENTE");

		// template upload, new version, approval
		MockMultipartFile first = new MockMultipartFile("file", "plantilla.docx", "application/octet-stream", docx);
		JsonNode created = JSON.readTree(dentist.client().send(MockMvcRequestBuilders.multipart("/api/document-templates").file(first)
				.param("code", SyntheticFidelityConfig.PREFIX + "AUD").param("name", "Plantilla sintetica auditoria").param("docClass", "PROCEDURE_CONSENT"))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		String templateId = created.get("templateId").asString();
		String v1 = created.get("version").get("id").asString();
		MockMultipartFile second = new MockMultipartFile("file", "plantilla2.docx", "application/octet-stream", TemplateApiIntegrationTest.syntheticDocx("", "ALAMBRE"));
		JsonNode v2n = JSON.readTree(dentist.client().send(MockMvcRequestBuilders.multipart("/api/document-templates/" + templateId + "/versions").file(second))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		String v2 = v2n.get("version").get("id").asString();
		for (String v : List.of(v1, v2)) {
			String base = "/api/document-templates/" + templateId + "/versions/" + v;
			dentist.client().put(base + "/fields", FidelityPdfIntegrationTest.FIELDS).andExpect(status().isOk());
			dentist.client().put(base + "/signers", FidelityPdfIntegrationTest.SIGNERS).andExpect(status().isOk());
			dentist.client().post(base + "/submit", null).andExpect(status().isOk());
			dentist.client().post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());
		}

		// create, fill (draft change), issue, remote signature of the patient, signature of the dentist, download, verification
		String id = createDocument(dentist, patient(LocalDate.now().minusYears(35)), templateId,
				participants(patientParticipant(), dentistParticipant(dentist.id())), 201).get("id").asString();
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"patient_phone\":\"3112223344\"}}").andExpect(status().isOk());
		JsonNode issued = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		approve(dentist, id);
		String patientP = participantId(issued, "PATIENT");
		JsonNode link = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/participants/" + patientP + "/signing-link", "{}")
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		String token = link.get("token").asString();
		String otp = link.get("otp").asString();
		String stroke = Base64.getEncoder().encodeToString(SignatureAreaTest.stroke(Color.RED));
		String wrong = otp.equals("000000") ? "111111" : "000000";
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/document").contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + token + "\",\"otp\":\"" + wrong + "\"}")).andExpect(status().isForbidden());
		mvc.perform(MockMvcRequestBuilders.post("/api/public/signing/sign").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token
				+ "\",\"otp\":\"" + otp + "\",\"signature\":{\"readComplete\":true,\"acceptedStatements\":[\"READ_COMPLETE\",\"EXPRESS_ACCEPTANCE\"],\"strokePng\":\""
				+ stroke + "\",\"decisions\":[]}}")).andExpect(status().isOk());
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + participantId(issued, "DENTIST") + "/sign", signBody(false, null, "[]"))
				.andExpect(status().isOk());
		MvcResult started = dentist.client().get("/api/patient-documents/" + id + "/pdf").andExpect(request().asyncStarted()).andReturn();
		mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk());
		dentist.client().post("/api/patient-documents/" + id + "/verify", "{}").andExpect(status().isOk());

		// a second document is rejected by a required participant, a third is annulled
		String rejectedId = createDocument(dentist, patient(LocalDate.now().minusYears(40)), templateId,
				participants(patientParticipant(), dentistParticipant(dentist.id())), 201).get("id").asString();
		JsonNode rejIssued = JSON.readTree(dentist.client().post("/api/patient-documents/" + rejectedId + "/issue", "{}").andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		dentist.client().post("/api/patient-documents/" + rejectedId + "/participants/" + participantId(rejIssued, "PATIENT") + "/reject", "{\"reason\":\"No desea firmar\"}")
				.andExpect(status().isOk());
		dentist.client().post("/api/patient-documents/" + id + "/annul", "{\"reason\":\"Documento emitido por error sintetico\"}").andExpect(status().isOk());

		// -- every step left an audit event tied to its template or document
		String tpl = "SELECT count(*) FROM audit_event WHERE event_type = :a AND details->>'templateId' = :b";
		assertThat(count(tpl, "TEMPLATE_UPLOADED", templateId)).isEqualTo(2L);               // first upload + new version
		assertThat(count(tpl, "TEMPLATE_VERSION_APPROVED", templateId)).isEqualTo(2L);
		// (the template-original download is audited and tested in TemplateApiIntegrationTest)
		String doc = "SELECT count(*) FROM audit_event WHERE event_type = :a AND details->>'documentId' = :b";
		assertThat(count(doc, "DOCUMENT_CREATED", id)).isEqualTo(1L);
		assertThat(count(doc, "DOCUMENT_DRAFT_CHANGED", id)).isEqualTo(1L);
		assertThat(count(doc, "DOCUMENT_ISSUED", id)).isEqualTo(1L);
		assertThat(count(doc, "DOCUMENT_SIGNED", id)).isEqualTo(2L);                         // one per participant
		assertThat(count(doc, "DOCUMENT_COMPLETED", id)).isEqualTo(1L);
		assertThat(count(doc, "DOCUMENT_DOWNLOADED", id)).isEqualTo(1L);
		assertThat(count(doc, "DOCUMENT_VERIFIED", id)).isEqualTo(1L);
		assertThat(count(doc, "DOCUMENT_ANNULLED", id)).isEqualTo(1L);
		assertThat(count(doc, "DOCUMENT_REJECTED", rejectedId)).isEqualTo(1L);
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'SIGNING_LINK_FAILED' AND details->>'documentId' = :a AND :b = :b", id, "x")).isEqualTo(1L);

		// -- the document's own history, in order
		List<String> events = jdbc.sql("SELECT event_type FROM document_event WHERE document_id = CAST(:d AS uuid) ORDER BY occurred_at, id").param("d", id)
				.query(String.class).list();
		assertThat(events).containsSubsequence("CREATED", "ISSUED", "SENT", "SIGNED", "SIGNED", "DOWNLOADED", "VERIFIED", "ANNULLED");

		// -- no secrets and no content in any audit entry or document event
		String everything = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event").query(String.class).single()
				+ jdbc.sql("SELECT string_agg(detail::text, ' ') FROM document_event").query(String.class).single();
		assertThat(everything).doesNotContain(token).doesNotContain("\"" + otp + "\"").doesNotContain(PASSWORD).doesNotContain(stroke.substring(0, 40))
				.doesNotContain("Paciente Sintetico").doesNotContain("3112223344").doesNotContain("Odontologo Sintetico").doesNotContain("RP-");
	}
}
