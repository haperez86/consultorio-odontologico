package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.overlay.FieldFiller;
import com.sonrisa.documents.overlay.SignatureArea;
import com.sonrisa.documents.overlay.SignatureAreaTest;
import com.sonrisa.documents.overlay.SyntheticFormPdf;
import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/**
 * Original format → base PDF → fields → signatures → final PDF, end to end through the API. The base PDF is an invented
 * one-page form (see {@link SyntheticFidelityConfig}); synthetic people only.
 */
class FidelityPdfIntegrationTest extends DocumentTestSupport {

	static final String LEGAL_TEXT = "Texto legal fijo de prueba que jamás debe ser alterado.";

	static final String FIELDS = """
			{"fields":[
			 {"key":"patient_name","label":"Nombre","type":"TEXT","required":true,"source":"PATIENT"},
			 {"key":"patient_document","label":"Documento","type":"TEXT","required":true,"source":"PATIENT"},
			 {"key":"patient_phone","label":"Telefono","type":"TEXT","required":false,"source":"PATIENT"},
			 {"key":"dentist_name","label":"Odontologo","type":"TEXT","required":true,"source":"PROFESSIONAL"},
			 {"key":"dentist_license","label":"Registro profesional","type":"TEXT","required":true,"source":"PROFESSIONAL"}
			]}""";
	static final String SIGNERS = """
			{"signers":[{"role":"PATIENT","required":true},{"role":"DENTIST","required":true},{"role":"WITNESS","required":false}]}""";

	private final FieldFiller filler = new FieldFiller();

	private static String sha(byte[] b) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
	}

	private byte[] download(Actor who, String id, String file) throws Exception {
		String url = "/api/patient-documents/" + id + "/pdf" + (file == null ? "" : "?file=" + file);
		MvcResult started = who.client().get(url).andExpect(request().asyncStarted()).andReturn();
		return mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsByteArray();
	}

	private static String text(byte[] pdf) throws Exception {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			return new PDFTextStripper().getText(doc);
		}
	}

	private static String strokeOf(Color color) throws Exception {
		return Base64.getEncoder().encodeToString(SignatureAreaTest.stroke(color));
	}

	private String sign(Actor who, String documentId, String participantId, String strokeBase64) throws Exception {
		return who.client().post("/api/patient-documents/" + documentId + "/participants/" + participantId + "/sign",
				signBody(strokeBase64 != null, strokeBase64, "[]")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
	}

	/** Creates and issues a document whose template is {@link #FIELDS}: nothing to fill by hand. */
	private JsonNode issuedDoc(Actor dentist, UUID patient, String template, String participantsJson) throws Exception {
		String id = createDocument(dentist, patient, template, participantsJson, 201).get("id").asString();
		JsonNode issued = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		approve(dentist, id);
		return issued;
	}

	private String witnessJson() {
		return "{\"role\":\"WITNESS\",\"fullName\":\"Testigo Sintetico\",\"documentType\":\"CC\",\"documentNumber\":\"777000\"}";
	}

	/** Pixels that changed between two renders, counted per signature area; anything outside every area is reported. */
	private record Diff(int[] perArea, int outside, BufferedImage after, List<SignatureArea> areas) {
	}

	private Diff diff(byte[] before, byte[] after, byte[] formWithBlanks) throws Exception {
		List<SignatureArea> areas = filler.locateSignatures(formWithBlanks, SyntheticFormPdf.config());
		BufferedImage a = SignatureAreaTest.render(before, 0);
		BufferedImage b = SignatureAreaTest.render(after, 0);
		int[] per = new int[areas.size()];
		int outside = 0;
		for (int y = 0; y < a.getHeight(); y++) {
			for (int x = 0; x < a.getWidth(); x++) {
				if (a.getRGB(x, y) == b.getRGB(x, y)) {
					continue;
				}
				boolean owned = false;
				for (int i = 0; i < areas.size(); i++) {
					if (SignatureAreaTest.inside(x, y, areas.get(i))) {
						per[i]++;
						owned = true;
					}
				}
				if (!owned) {
					outside++;
				}
			}
		}
		return new Diff(per, outside, b, areas);
	}

	@Test
	void adultWithWitnessGoesFromTheFormatToASignedPdfWithEverySignatureInItsOwnArea() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + "ADULT", FIELDS, SIGNERS, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(35));
		JsonNode draft = createDocument(dentist, patient, template,
				participants(patientParticipant(), dentistParticipant(dentist.id()), witnessJson()), 201);
		String id = draft.get("id").asString();

		// The preview is the same page, marked as a preview in its margin.
		byte[] preview = dentist.client().get("/api/patient-documents/" + id + "/preview").andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsByteArray();
		assertThat(text(preview)).contains("VISTA PREVIA").contains(LEGAL_TEXT).contains("Paciente Sintetico");

		JsonNode issued = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		approve(dentist, id);
		byte[] unsigned = download(dentist, id, "issued");
		assertThat(sha(unsigned)).isEqualTo(issued.get("unsignedPdfSha256").asString());
		assertThat(FidelityPdfService.isFidelityPdf(unsigned)).isTrue();

		// Fully filled for the patient: patient, professional (official profile) and signers; legal text untouched.
		String printed = text(unsigned);
		String professionalName = jdbc.sql("SELECT field_values->>'dentist_name' FROM patient_document WHERE id = CAST(:i AS uuid)")
				.param("i", id).query(String.class).single();
		assertThat(printed).contains(LEGAL_TEXT).contains("Paciente Sintetico").contains(professionalName).contains("Testigo Sintetico")
				.doesNotContain("VISTA PREVIA");
		try (PDDocument d = Loader.loadPDF(unsigned)) {
			assertThat(d.getNumberOfPages()).isEqualTo(1);
		}
		// Nothing but the values changed relative to the blank format.
		Diff valuesOnly = diff(SyntheticFormPdf.build(), unsigned, SyntheticFormPdf.build());
		assertThat(valuesOnly.perArea()).containsOnly(0, 0, 0); // signature areas are still empty

		String patientP = participantId(issued, "PATIENT");
		String dentistP = participantId(issued, "DENTIST");
		String witnessP = participantId(issued, "WITNESS");
		sign(dentist, id, patientP, strokeOf(Color.RED));
		sign(dentist, id, dentistP, null); // authenticated session, no drawing
		sign(dentist, id, witnessP, strokeOf(Color.BLUE));

		JsonNode signed = JSON.readTree(dentist.client().get("/api/patient-documents/" + id).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(signed.get("status").asString()).isEqualTo("FIRMADO");
		byte[] fin = download(dentist, id, null);
		String finalSha = signed.get("finalPdfSha256").asString();
		assertThat(sha(fin)).isEqualTo(finalSha).isNotEqualTo(sha(unsigned));
		assertThat(sha(download(dentist, id, "issued"))).as("the issued PDF is kept as it was").isEqualTo(sha(unsigned));

		// Only the three areas changed; each holds its participant's mark and nothing else.
		Diff d = diff(unsigned, fin, SyntheticFormPdf.build());
		assertThat(d.outside()).as("pixels changed outside the signature areas").isZero();
		assertThat(d.perArea()[0]).as("patient area").isGreaterThan(100);
		assertThat(d.perArea()[1]).as("dentist area (text mark)").isGreaterThan(20);
		assertThat(d.perArea()[2]).as("witness area").isGreaterThan(100);
		assertThat(text(fin)).contains(LEGAL_TEXT).contains("Firma electrónica autenticada");
		assertThat(FidelityPdfService.isFidelityPdf(fin)).isTrue();

		// Changing a single byte afterwards invalidates the hash; the stored one still identifies the original bytes.
		byte[] altered = fin.clone();
		altered[altered.length / 2] ^= 0x01;
		assertThat(sha(altered)).isNotEqualTo(finalSha);
	}

	@Test
	void anOptionalWitnessDoesNotBlockClosingAndLeavesItsAreaBlank() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + "OPT", FIELDS, SIGNERS, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(40));
		JsonNode issued = issuedDoc(dentist, patient, template,
				participants(patientParticipant(), dentistParticipant(dentist.id()), witnessJson()));
		String id = issued.get("id").asString();
		byte[] unsigned = download(dentist, id, "issued");

		sign(dentist, id, participantId(issued, "PATIENT"), strokeOf(Color.RED));
		sign(dentist, id, participantId(issued, "DENTIST"), null);
		// A required signature pending prevents closing; with the required ones in, the witness is optional.
		assertThat(statusOf(id)).isEqualTo("PARCIALMENTE_FIRMADO");
		dentist.client().post("/api/patient-documents/" + id + "/complete", "{}").andExpect(status().isOk());
		byte[] fin = download(dentist, id, null);
		Diff d = diff(unsigned, fin, SyntheticFormPdf.build());
		assertThat(d.outside()).isZero();
		assertThat(d.perArea()[2]).as("untouched witness area").isZero();
		assertThat(d.perArea()[0]).isGreaterThan(100);
	}

	@Test
	void aRequiredPendingSignatureBlocksClosing() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + "REQ", FIELDS, SIGNERS, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(40));
		JsonNode issued = issuedDoc(dentist, patient, template, participants(patientParticipant(), dentistParticipant(dentist.id())));
		String id = issued.get("id").asString();
		sign(dentist, id, participantId(issued, "PATIENT"), strokeOf(Color.RED));
		dentist.client().post("/api/patient-documents/" + id + "/complete", "{}").andExpect(status().isConflict());
		assertThat(jdbc.sql("SELECT final_pdf_file_id IS NULL FROM patient_document WHERE id = CAST(:i AS uuid)").param("i", id)
				.query(Boolean.class).single()).isTrue();
	}

	@Test
	void aMinorsColumnIsSignedByTheLegalRepresentativeAndNotByTheChild() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + "MINOR", FIELDS, SIGNERS, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(9));
		String rep = "{\"role\":\"LEGAL_REPRESENTATIVE\",\"representativeId\":\"" + representative(child) + "\"}";
		JsonNode issued = issuedDoc(dentist, child, template, participants(patientParticipant(), rep, dentistParticipant(dentist.id())));
		String id = issued.get("id").asString();
		byte[] unsigned = download(dentist, id, "issued");
		String printed = text(unsigned);
		// The child's data stays in the patient section; the representative's data goes to the signature column.
		assertThat(printed).contains("Paciente Sintetico").contains("Representante Sintetico");
		assertThat(countOf(printed, "Paciente Sintetico")).as("the child's name appears once: in the patient section").isEqualTo(1);

		sign(dentist, id, participantId(issued, "LEGAL_REPRESENTATIVE"), strokeOf(Color.RED));
		sign(dentist, id, participantId(issued, "DENTIST"), null);
		dentist.client().post("/api/patient-documents/" + id + "/complete", "{}").andExpect(status().isOk());
		Diff d = diff(unsigned, download(dentist, id, null), SyntheticFormPdf.build());
		assertThat(d.outside()).isZero();
		assertThat(d.perArea()[0]).as("representative signed in the patient column").isGreaterThan(100);
	}

	@Test
	void issuingIsRefusedWhenTheFormatCannotBeFilledCompletely() throws Exception {
		Actor dentist = actor("DENTIST");
		// No dentist and no professional fields in the template: the format's professional blanks would stay empty.
		String template = approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + "GAP", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(40));
		JsonNode draft = createDocument(dentist, patient, template, participants(patientParticipant()), 201);
		String id = draft.get("id").asString();
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"observations\":\"x\"}}").andExpect(status().isOk());
		String body = dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isUnprocessableEntity())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(body).contains("Faltan datos para diligenciar el formato");
		assertThat(statusOf(id)).isEqualTo("BORRADOR");
	}

	@Test
	void templatesWithoutAFieldMapKeepTheStructuredRenderer() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "LEGACY_PATH", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		JsonNode issued = issued(dentist, patient(LocalDate.now().minusYears(40)), template, participants(patientParticipant()));
		assertThat(FidelityPdfService.isFidelityPdf(download(dentist, issued.get("id").asString(), "issued"))).isFalse();
	}

	private static int countOf(String haystack, String needle) {
		int n = 0;
		for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + 1)) {
			n++;
		}
		return n;
	}
}
