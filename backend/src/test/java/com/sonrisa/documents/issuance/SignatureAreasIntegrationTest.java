package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.sonrisa.documents.templates.TemplateApiIntegrationTest;

import tools.jackson.databind.JsonNode;

/**
 * H-03: every participant signs in an area of their own, and a format that lacks that area is refused instead of
 * hiding or misplacing the signature. Synthetic data only.
 */
class SignatureAreasIntegrationTest extends DocumentTestSupport {

	private String sign(Actor who, String documentId, String participantId, String body, int expected) throws Exception {
		return who.client().post("/api/patient-documents/" + documentId + "/participants/" + participantId + "/sign", body)
				.andExpect(status().is(expected)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	/** Uploads a DOCX that prints only the places in {@code places} (plus the patient's) and leaves it IN_REVIEW. */
	private String[] inReview(Actor dentist, String code, String places, String signersJson) throws Exception {
		JsonNode created = upload(dentist, code, TemplateApiIntegrationTest.syntheticDocx(places, "DIENTE"));
		String template = created.get("templateId").asString();
		String base = "/api/document-templates/" + template + "/versions/" + created.get("version").get("id").asString();
		dentist.client().put(base + "/fields", FIELDS_BASIC).andExpect(status().isOk());
		dentist.client().put(base + "/signers", signersJson).andExpect(status().isOk());
		dentist.client().post(base + "/submit", null).andExpect(status().isOk());
		return new String[] { template, base };
	}

	private byte[] finalPdf(Actor who, String id) throws Exception {
		var started = who.client().get("/api/patient-documents/" + id + "/pdf?file=final")
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted()).andReturn();
		return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch(started))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
	}

	private static String text(byte[] pdf) throws Exception {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			return new PDFTextStripper().getText(doc);
		}
	}

	@Test
	void aRequiredSignerWithoutAnAreaBlocksTheApprovalAndTheMessageNamesWhoNeedsOne() throws Exception {
		Actor dentist = actor("DENTIST");
		// The format only prints «Firma del paciente»; the dentist is required, so there is nowhere for their signature.
		String[] v = inReview(dentist, "AREA_NO_DENTIST", "", SIGNERS_PATIENT_DENTIST);
		dentist.client().post(v[1] + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("odontólogo tratante")))
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("área de firma")));
		assertThat(jdbc.sql("SELECT status FROM document_template_version WHERE id = CAST(:id AS uuid)")
				.param("id", v[1].substring(v[1].lastIndexOf('/') + 1)).query(String.class).single()).isEqualTo("IN_REVIEW");
		// Nothing was invented or moved: the same format with its own dentist area is approved.
		approvedTemplate(dentist, "AREA_WITH_DENTIST", FIELDS_BASIC, SIGNERS_PATIENT_DENTIST, "DIENTE");
	}

	@Test
	void anOptionalSignerWithoutAnAreaCanBeApprovedButCannotBeAddedToADocument() throws Exception {
		Actor dentist = actor("DENTIST");
		String[] v = inReview(dentist, "AREA_NO_WITNESS", "", SIGNERS_WITH_OPTIONAL_WITNESS);
		dentist.client().post(v[1] + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());
		UUID adult = patient(LocalDate.now().minusYears(40));
		// Adult without the optional witness: nothing is missing.
		createDocument(dentist, adult, v[0], participants(patientParticipant()), 201);
		// With a witness there is no area to show their signature: refused, never drawn in another participant's space.
		String body = "{\"patientId\":\"" + adult + "\",\"templateId\":\"" + v[0] + "\",\"participants\":"
				+ participants(patientParticipant(), witnessParticipant()) + "}";
		dentist.client().post("/api/patient-documents", body).andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("testigo")));
	}

	@Test
	void eachSignatureAndNameLandsUnderTheCaptionOfItsOwnParticipant() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "AREA_ALL", FIELDS_BASIC,
				"{\"signers\":[{\"role\":\"PATIENT\",\"required\":true},{\"role\":\"DENTIST\",\"required\":true},{\"role\":\"WITNESS\",\"required\":false}]}", "DIENTE");
		UUID adult = patient(LocalDate.now().minusYears(40));
		JsonNode doc = issued(dentist, adult, template, participants(patientParticipant(), dentistParticipant(dentist.id()), witnessParticipant()));
		String id = doc.get("id").asString();
		sign(dentist, id, participantId(doc, "WITNESS"), signBody(true, stroke(), "[]"), 200);
		sign(dentist, id, participantId(doc, "DENTIST"), signBody(false, null, "[]"), 200);
		sign(dentist, id, participantId(doc, "PATIENT"), signBody(true, stroke(), AUTHORIZE_PHOTOS), 200);
		String t = text(finalPdf(dentist, id));
		// The synthetic format prints the dentist's place, then the witness's, then the patient's.
		int dentistCaption = t.indexOf("Firma del odontólogo tratante");
		int witnessCaption = t.indexOf("Firma del testigo");
		int patientCaption = t.indexOf("Firma del paciente");
		assertThat(dentistCaption).isGreaterThanOrEqualTo(0).isLessThan(witnessCaption);
		assertThat(witnessCaption).isLessThan(patientCaption);
		int witnessName = t.indexOf("Testigo Sintetico", witnessCaption);
		int patientName = t.indexOf("Paciente Sintetico - ", patientCaption);
		assertThat(witnessName).isGreaterThan(witnessCaption).isLessThan(patientCaption);
		assertThat(patientName).isGreaterThan(patientCaption);
		// The witness's name does not appear in the dentist's or the patient's area.
		assertThat(t.substring(dentistCaption, witnessCaption)).doesNotContain("Testigo Sintetico").doesNotContain("Paciente Sintetico - ");
		assertThat(t.substring(patientCaption)).doesNotContain("Testigo Sintetico");
	}

	@Test
	void aMinorsRepresentativeSignsInThePatientAreaAndTheChildsOwnSlotStaysEmpty() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "AREA_MINOR", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		String rep = "{\"role\":\"LEGAL_REPRESENTATIVE\",\"representativeId\":\"" + representative(child) + "\"}";
		JsonNode doc = issued(dentist, child, template, participants(patientParticipant(), rep));
		String id = doc.get("id").asString();
		sign(dentist, id, participantId(doc, "LEGAL_REPRESENTATIVE"), signBody(true, stroke(), "[{\"key\":\"authorize_photos\",\"decision\":\"DENY\"}]"), 200);
		dentist.client().post("/api/patient-documents/" + id + "/complete", "{}").andExpect(status().isOk());
		String t = text(finalPdf(dentist, id));
		int caption = t.indexOf("Firma del paciente");
		assertThat(caption).isGreaterThanOrEqualTo(0);
		// The representative's name and document appear in the patient/representative area; the child never signs there.
		assertThat(t.substring(caption)).contains("Representante Sintetico - CC R");
		assertThat(t.substring(caption)).doesNotContain("Paciente Sintetico - ");
	}
}
