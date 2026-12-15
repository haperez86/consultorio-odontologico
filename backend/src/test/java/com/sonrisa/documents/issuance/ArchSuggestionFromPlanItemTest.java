package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.sonrisa.documents.overlay.SyntheticFormPdf;
import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/**
 * The arch suggestion comes only from the tooth of the treatment-plan item linked to the document. It is a hint: it is never
 * stored as a confirmed selection, the dentist must confirm it, and an item of another patient cannot be linked. Synthetic data.
 */
class ArchSuggestionFromPlanItemTest extends DocumentTestSupport {

	private String template(Actor dentist) throws Exception {
		return approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + "ARCH_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(),
				FidelityPdfIntegrationTest.FIELDS, FidelityPdfIntegrationTest.SIGNERS, "DIENTE");
	}

	/** A record with one open plan and one item for the tooth; returns the item id. */
	private UUID itemFor(UUID patient, UUID opener, Integer tooth) {
		UUID record = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO clinical_record (id, patient_id, opened_by, record_number, record_number_source, record_number_set_at, record_number_set_by)
				VALUES (:id, :p, :u, :n, 'PHYSICAL', now(), :u)""").param("id", record).param("p", patient).param("u", opener)
				.param("n", "H-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase()).update();
		UUID plan = UUID.randomUUID();
		jdbc.sql("INSERT INTO treatment_plan (id, record_id, title, created_by) VALUES (:id, :r, 'Plan sintético', :u)").param("id", plan)
				.param("r", record).param("u", opener).update();
		UUID item = UUID.randomUUID();
		jdbc.sql("INSERT INTO treatment_item (id, plan_id, record_id, seq, description, tooth_code) VALUES (:id, :p, :r, 1, 'Conducto sintético', :t)")
				.param("id", item).param("p", plan).param("r", record).param("t", tooth).update();
		return item;
	}

	private JsonNode create(Actor dentist, UUID patient, String template, UUID item, int expected) throws Exception {
		String body = "{\"patientId\":\"" + patient + "\",\"templateId\":\"" + template + "\",\"treatmentItemId\":\"" + item
				+ "\",\"participants\":" + participants(patientParticipant(), dentistParticipant(dentist.id())) + "}";
		return JSON.readTree(dentist.client().post("/api/patient-documents", body).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}

	private JsonNode arch(JsonNode doc) {
		for (JsonNode s : doc.get("selections")) {
			if ("arcada".equals(s.get("key").asString())) {
				return s;
			}
		}
		throw new AssertionError("no arcada group");
	}

	private JsonNode view(Actor who, String id) throws Exception {
		return JSON.readTree(who.client().get("/api/patient-documents/" + id).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}

	@Test
	void theToothOfTheLinkedItemSuggestsTheArchButNothingIsSelected() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist);
		UUID patient = patient(LocalDate.now().minusYears(30));
		for (int[] c : new int[][] { { 16, 1 }, { 26, 1 }, { 36, 2 }, { 46, 2 } }) {
			UUID item = itemFor(patient, dentist.id(), c[0]);
			JsonNode doc = create(dentist, patient, template, item, 201);
			JsonNode group = arch(doc);
			assertThat(group.get("suggested").toString()).as("tooth " + c[0]).isEqualTo(c[1] == 1 ? "[\"SUPERIOR\"]" : "[\"INFERIOR\"]");
			assertThat(group.get("confirmed")).as("never preselected").isEmpty();
			assertThat(group.get("suggestionSource").asString()).contains("plan de tratamiento");
			patient = patient(LocalDate.now().minusYears(30)); // one record per patient
		}
	}

	@Test
	void anItemWithoutToothOrADocumentWithoutItemSuggestsNothing() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist);
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID item = itemFor(patient, dentist.id(), null);
		assertThat(arch(create(dentist, patient, template, item, 201)).get("suggested")).isEmpty();
		UUID other = patient(LocalDate.now().minusYears(30));
		assertThat(arch(createDocument(dentist, other, template, participants(patientParticipant(), dentistParticipant(dentist.id())), 201)).get("suggested"))
				.isEmpty();
	}

	@Test
	void anItemOfAnotherPatientCannotBeLinked() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist);
		UUID owner = patient(LocalDate.now().minusYears(30));
		UUID item = itemFor(owner, dentist.id(), 16);
		UUID intruder = patient(LocalDate.now().minusYears(30));
		// the intruder has a record of its own, so the item is simply not theirs
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", UUID.randomUUID()).param("p", intruder)
				.param("u", dentist.id()).update();
		JsonNode refused = create(dentist, intruder, template, item, 422);
		assertThat(refused.get("detail").asString()).contains("no pertenece al paciente");
		assertThat(jdbc.sql("SELECT count(*) FROM patient_document WHERE patient_id = :p").param("p", intruder).query(Integer.class).single()).isZero();
		// a patient without any record cannot link an item either
		UUID noRecord = patient(LocalDate.now().minusYears(30));
		assertThat(create(dentist, noRecord, template, item, 422).get("detail").asString()).contains("no tiene historia clínica");
		// and a random id is refused as well
		create(dentist, owner, template, UUID.randomUUID(), 422);
	}

	@Test
	void theSuggestionMustBeConfirmedAndWithoutItIssuingStaysBlocked() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist);
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID item = itemFor(patient, dentist.id(), 36);
		String id = create(dentist, patient, template, item, 201).get("id").asString();

		// not confirmed: issuing is refused and nothing is half issued, even though the suggestion is visible
		String refusal = dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().is(422)).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(refusal).contains("debe confirmar estas selecciones").contains("Arcada");
		assertThat(jdbc.sql("SELECT status FROM patient_document WHERE id = :id").param("id", UUID.fromString(id)).query(String.class).single())
				.isEqualTo("BORRADOR");
		assertThat(jdbc.sql("SELECT field_values::text FROM patient_document WHERE id = :id").param("id", UUID.fromString(id)).query(String.class)
				.single()).doesNotContain("INFERIOR");

		// the dentist confirms explicitly: now the group is confirmed and audited
		JsonNode confirmed = JSON.readTree(dentist.client().put("/api/patient-documents/" + id + "/selections",
				"{\"selections\":{\"arcada\":{\"codes\":[\"INFERIOR\"]}}}").andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
		assertThat(arch(confirmed).get("confirmed").toString()).isEqualTo("[\"INFERIOR\"]");
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_DRAFT_CHANGED' AND details->>'documentId' = :id")
				.param("id", id).query(Integer.class).single()).isPositive();

		if (SyntheticFormPdf.hasSquareFont()) {
			dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk());
			assertThat(view(dentist, id).get("status").asString()).isEqualTo("PENDIENTE_FIRMA");
		}
		else {
			assumeTrue(false, "no system font with the square glyph: the issuing step is covered by the Chrome run");
		}
	}

	@Test
	void whoCannotIssueCannotConfirmNorSeeTheSuggestion() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = template(dentist);
		UUID patient = patient(LocalDate.now().minusYears(30));
		String id = create(dentist, patient, template, itemFor(patient, dentist.id(), 16), 201).get("id").asString();
		Actor assistant = actor("ASSISTANT");
		assistant.client().put("/api/patient-documents/" + id + "/selections", "{\"selections\":{\"arcada\":{\"codes\":[\"SUPERIOR\"]}}}")
				.andExpect(status().isForbidden());
		assertThat(jdbc.sql("SELECT field_values::text FROM patient_document WHERE id = :id").param("id", UUID.fromString(id)).query(String.class)
				.single()).doesNotContain("SUPERIOR");
	}
}
