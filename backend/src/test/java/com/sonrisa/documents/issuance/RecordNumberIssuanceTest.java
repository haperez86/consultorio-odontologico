package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/**
 * The clinical record number in issued documents: it comes from the patient's clinical record, blocks only the formats whose
 * map requires it, and stays frozen in the issued document. Synthetic data only.
 */
class RecordNumberIssuanceTest extends DocumentTestSupport {

	private String template(Actor dentist, String kind) throws Exception {
		return approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + kind + "_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(),
				FidelityPdfIntegrationTest.FIELDS, FidelityPdfIntegrationTest.SIGNERS, "DIENTE");
	}

	private void record(UUID patient, UUID opener, String number) {
		if (number == null) {
			jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", UUID.randomUUID())
					.param("p", patient).param("u", opener).update();
		}
		else {
			jdbc.sql("""
					INSERT INTO clinical_record (id, patient_id, opened_by, record_number, record_number_source, record_number_set_at, record_number_set_by)
					VALUES (:id, :p, :u, :n, 'PHYSICAL', now(), :u)""").param("id", UUID.randomUUID()).param("p", patient).param("u", opener)
					.param("n", number).update();
		}
	}

	private String participantsOf(Actor dentist) {
		return participants(patientParticipant(), dentistParticipant(dentist.id()));
	}

	private String issueBody(Actor dentist, String id, int expected) throws Exception {
		return dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().is(expected)).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	private String text(byte[] pdf) throws Exception {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			return new PDFTextStripper().getText(doc);
		}
	}

	private byte[] download(Actor who, String id, String file) throws Exception {
		MvcResult started = who.client().get("/api/patient-documents/" + id + "/pdf?file=" + file).andExpect(request().asyncStarted()).andReturn();
		return mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
	}

	@Test
	void aFormatThatRequiresTheNumberCannotBeIssuedWithoutRecordOrWithAnUnnumberedRecord() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist, "RECREQ");
		for (boolean withRecord : new boolean[] { false, true }) {
			UUID patient = patient(LocalDate.now().minusYears(35));
			if (withRecord) {
				record(patient, dentist.id(), null);
			}
			String id = createDocument(dentist, patient, template, participantsOf(dentist), 201).get("id").asString();
			assertThat(issueBody(dentist, id, 422)).contains("no tiene número de historia clínica");
			assertThat(jdbc.sql("SELECT status FROM patient_document WHERE id = :id").param("id", UUID.fromString(id)).query(String.class).single())
					.as("nothing is half issued").isEqualTo("BORRADOR");
			// the preview tolerates the missing number
			dentist.client().get("/api/patient-documents/" + id + "/preview").andExpect(status().isOk());
		}
	}

	@Test
	void withTheNumberAssignedTheDocumentPrintsItAndKeepsItFrozen() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist, "RECREQ");
		UUID patient = patient(LocalDate.now().minusYears(35));
		String number = "H-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		record(patient, dentist.id(), number);
		String id = createDocument(dentist, patient, template, participantsOf(dentist), 201).get("id").asString();
		assertThat(text(dentist.client().get("/api/patient-documents/" + id + "/preview").andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsByteArray())).contains(number);

		JsonNode issued = JSON.readTree(issueBody(dentist, id, 200));
		assertThat(issued.get("fieldValues").get("record_number").asString()).isEqualTo(number);
		assertThat(text(download(dentist, id, "issued"))).contains(number);
		assertThat(jdbc.sql("SELECT field_values->>'record_number' FROM patient_document WHERE id = :id").param("id", UUID.fromString(id))
				.query(String.class).single()).isEqualTo(number);
		// the number of the record can never change afterwards, so a document keeps matching its record
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql("UPDATE clinical_record SET record_number = 'OTRO' WHERE patient_id = :p")
				.param("p", patient).update()).hasMessageContaining("permanent");
	}

	@Test
	void aTypedValueNeverReplacesTheRecordNumber() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist, "RECREQ");
		UUID patient = patient(LocalDate.now().minusYears(35));
		String n777 = "H-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		record(patient, dentist.id(), n777);
		String id = createDocument(dentist, patient, template, participantsOf(dentist), 201).get("id").asString();
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"record_number\":\"FALSO-1\"}}").andExpect(status().is4xxClientError());
		JsonNode issued = JSON.readTree(issueBody(dentist, id, 200));
		assertThat(issued.get("fieldValues").get("record_number").asString()).isEqualTo(n777);
	}

	@Test
	void anOptionalNumberIsPrintedWhenThereIsOneAndSkippedWhenThereIsNot() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist, "RECOPT");
		UUID without = patient(LocalDate.now().minusYears(35));
		String a = createDocument(dentist, without, template, participantsOf(dentist), 201).get("id").asString();
		assertThat(JSON.readTree(issueBody(dentist, a, 200)).get("fieldValues").has("record_number")).isFalse();
		UUID with = patient(LocalDate.now().minusYears(35));
		String n55 = "H-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		record(with, dentist.id(), n55);
		String b = createDocument(dentist, with, template, participantsOf(dentist), 201).get("id").asString();
		issueBody(dentist, b, 200);
		assertThat(text(download(dentist, b, "issued"))).contains(n55);
	}

	@Test
	void aFormatThatDoesNotPrintTheNumberIsNotAffectedByItsAbsence() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist, "PLAIN");
		UUID patient = patient(LocalDate.now().minusYears(35));
		String id = createDocument(dentist, patient, template, participantsOf(dentist), 201).get("id").asString();
		issueBody(dentist, id, 200);
		assertThat(jdbc.sql("SELECT status FROM patient_document WHERE id = :id").param("id", UUID.fromString(id)).query(String.class).single())
				.isEqualTo("PENDIENTE_FIRMA");
	}
}
