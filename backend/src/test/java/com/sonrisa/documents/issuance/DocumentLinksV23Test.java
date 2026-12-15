package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * V23: documents hang from the clinical history and from a procedure of the plan, with one official PDF. Cases V23-01..17.
 * Synthetic data only.
 */
class DocumentLinksV23Test extends DocumentTestSupport {

	// ---- fixtures --------------------------------------------------------------------------------------------------

	/** The template of that code, created once per schema; the code decides the link policy, so it cannot be randomized. */
	private String template(Actor dentist, String code, String docClass) throws Exception {
		var existing = jdbc.sql("SELECT id FROM document_template WHERE code = :c").param("c", code).query(UUID.class).optional();
		if (existing.isPresent()) {
			return existing.get().toString();
		}
		String id = approvedTemplate(dentist, code, FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		jdbc.sql("UPDATE document_template SET doc_class = :k WHERE id = CAST(:i AS uuid)").param("k", docClass).param("i", id).update();
		return id;
	}

	private UUID recordOf(UUID patient, UUID opener) {
		var existing = jdbc.sql("SELECT id FROM clinical_record WHERE patient_id = :p").param("p", patient).query(UUID.class).optional();
		if (existing.isPresent()) {
			return existing.get();
		}
		UUID record = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO clinical_record (id, patient_id, opened_by, record_number, record_number_source, record_number_set_at, record_number_set_by)
				VALUES (:id, :p, :u, :n, 'PHYSICAL', now(), :u)""").param("id", record).param("p", patient).param("u", opener)
				.param("n", "H-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase()).update();
		return record;
	}

	/** A treatment item with the given statuses on its own plan; returns the item id. */
	private UUID item(UUID patient, UUID opener, String planStatus, String itemStatus) {
		UUID record = recordOf(patient, opener);
		UUID plan = UUID.randomUUID();
		jdbc.sql("INSERT INTO treatment_plan (id, record_id, title, status, created_by) VALUES (:id, :r, 'Plan sintético', :s, :u)")
				.param("id", plan).param("r", record).param("s", planStatus).param("u", opener).update();
		UUID item = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO treatment_item (id, plan_id, record_id, seq, description, tooth_code, status)
				VALUES (:id, :p, :r, 1, 'Procedimiento sintético', 16, :s)""").param("id", item).param("p", plan).param("r", record)
				.param("s", itemStatus).update();
		return item;
	}

	private String createBody(UUID patient, String template, UUID item, UUID encounter) {
		return "{\"patientId\":\"" + patient + "\",\"templateId\":\"" + template + "\""
				+ (item == null ? "" : ",\"treatmentItemId\":\"" + item + "\"")
				+ (encounter == null ? "" : ",\"encounterId\":\"" + encounter + "\"")
				+ ",\"participants\":" + participants(patientParticipant()) + "}";
	}

	private JsonNode create(Actor who, UUID patient, String template, UUID item, int expected) throws Exception {
		return JSON.readTree(who.client().post("/api/patient-documents", createBody(patient, template, item, null))
				.andExpect(status().is(expected)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	/** Creates the document linked to the item, issues it and has the dentist approve it; returns the issued view. */
	private JsonNode issuedWithItem(Actor dentist, UUID patient, String template, UUID item) throws Exception {
		JsonNode doc = create(dentist, patient, template, item, 201);
		String id = doc.get("id").asString();
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"observations\":\"Texto sintetico\"}}")
				.andExpect(status().isOk());
		JsonNode issued = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}")
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		approve(dentist, id);
		return issued;
	}

	private JsonNode list(Actor who, UUID patient, UUID item, int expected) throws Exception {
		String url = "/api/patient-documents?patientId=" + patient + (item == null ? "" : "&treatmentItemId=" + item);
		return JSON.readTree(who.client().get(url).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}

	private long events(String type, String documentId) {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = :t AND details->>'documentId' = :d")
				.param("t", type).param("d", documentId).query(Long.class).single();
	}

	private long rejections(UUID patient, String reason) {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_LINK_REJECTED' AND details->>'patientId' = :p AND details->>'reason' = :r")
				.param("p", patient.toString()).param("r", reason).query(Long.class).single();
	}

	private static String sha256(byte[] bytes) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	// ---- cases -----------------------------------------------------------------------------------------------------

	/** V23-01: the document is tied to the history of the same patient, and the relation is on the audit trail. */
	@Test
	void v23_01_aDocumentIsTiedToTheHistoryOfItsPatientAndAudited() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID record = recordOf(patient, dentist.id());
		String tpl = template(dentist, "V23_GENERAL", "PROCEDURE_CONSENT");
		JsonNode doc = create(dentist, patient, tpl, null, 201);
		JsonNode row = list(dentist, patient, null, 200).get(0);
		assertThat(row.get("recordId").asString()).isEqualTo(record.toString());
		assertThat(row.get("classification").asString()).isEqualTo("HISTORY");
		assertThat(events("DOCUMENT_LINKED", doc.get("id").asString())).isEqualTo(1);
		String details = jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'DOCUMENT_LINKED' AND details->>'documentId' = :d")
				.param("d", doc.get("id").asString()).query(String.class).single();
		assertThat(details).contains(record.toString()).doesNotContain("Sintetico");
	}

	/** V23-02: an eligible item of the same patient is accepted and the document shows as a procedure document. */
	@Test
	void v23_02_anEligibleItemOfThePatientIsAccepted() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID item = item(patient, dentist.id(), "PROPUESTO", "PENDIENTE");
		String tpl = template(dentist, "V23_GENERAL", "PROCEDURE_CONSENT");
		JsonNode doc = create(dentist, patient, tpl, item, 201);
		JsonNode row = list(dentist, patient, null, 200).get(0);
		assertThat(row.get("treatmentItemId").asString()).isEqualTo(item.toString());
		assertThat(row.get("classification").asString()).isEqualTo("TREATMENT_ITEM");
		assertThat(events("DOCUMENT_LINKED", doc.get("id").asString())).isEqualTo(1);
	}

	/** V23-03: an item of another patient is refused, nothing is created and the refusal is audited. */
	@Test
	void v23_03_anItemOfAnotherPatientIsRejected() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID other = patient(LocalDate.now().minusYears(40));
		recordOf(patient, dentist.id());
		UUID foreign = item(other, dentist.id(), "PROPUESTO", "PENDIENTE");
		String tpl = template(dentist, "V23_GENERAL", "PROCEDURE_CONSENT");
		JsonNode error = create(dentist, patient, tpl, foreign, 422);
		assertThat(error.get("detail").asString()).contains("no pertenece al paciente");
		assertThat(list(dentist, patient, null, 200)).isEmpty();
		assertThat(rejections(patient, "ITEM_NOT_OF_PATIENT")).isEqualTo(1);
	}

	/** V23-04: an encounter of another record is refused. */
	@Test
	void v23_04_anEncounterOfAnotherRecordIsRejected() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		recordOf(patient, dentist.id());
		String tpl = template(dentist, "V23_GENERAL", "PROCEDURE_CONSENT");
		dentist.client().post("/api/patient-documents", createBody(patient, tpl, null, UUID.randomUUID()))
				.andExpect(status().isUnprocessableEntity());
		assertThat(list(dentist, patient, null, 200)).isEmpty();
	}

	/** V23-05: CONDUCTOS needs an item. */
	@Test
	void v23_05_conductosWithoutAnItemIsRejected() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		recordOf(patient, dentist.id());
		String tpl = template(dentist, "CONDUCTOS", "PROCEDURE_CONSENT");
		JsonNode error = create(dentist, patient, tpl, null, 422);
		assertThat(error.get("detail").asString()).contains("requiere un procedimiento");
		assertThat(rejections(patient, "ITEM_REQUIRED")).isEqualTo(1);
		assertThat(list(dentist, patient, null, 200)).isEmpty();
	}

	/** V23-06: ORTODONCIA needs an item, also for a patient with no history at all. */
	@Test
	void v23_06_ortodonciaWithoutAnItemIsRejectedEvenWithoutHistory() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		String tpl = template(dentist, "ORTODONCIA", "PROCEDURE_CONSENT");
		create(dentist, patient, tpl, null, 422);
		assertThat(list(dentist, patient, null, 200)).isEmpty();
	}

	/** V23-07: CONDUCTOS and ORTODONCIA are accepted with an in-progress item of an in-progress plan. */
	@Test
	void v23_07_requiredTypesAreAcceptedWithAnEligibleItem() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID pending = item(patient, dentist.id(), "PROPUESTO", "PENDIENTE");
		UUID running = item(patient, dentist.id(), "EN_CURSO", "EN_CURSO");
		create(dentist, patient, template(dentist, "CONDUCTOS", "PROCEDURE_CONSENT"), pending, 201);
		create(dentist, patient, template(dentist, "ORTODONCIA", "PROCEDURE_CONSENT"), running, 201);
		assertThat(list(dentist, patient, null, 200)).hasSize(2);
	}

	/** V23-08: a finished item does not take new documents. */
	@Test
	void v23_08_aFinishedItemIsRejected() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID done = item(patient, dentist.id(), "EN_CURSO", "REALIZADO");
		JsonNode error = create(dentist, patient, template(dentist, "CONDUCTOS", "PROCEDURE_CONSENT"), done, 422);
		assertThat(error.get("detail").asString()).contains("pendiente o en curso");
		assertThat(rejections(patient, "ITEM_NOT_ELIGIBLE")).isEqualTo(1);
	}

	/** V23-09: a cancelled item does not take new documents. */
	@Test
	void v23_09_aCancelledItemIsRejected() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID cancelled = item(patient, dentist.id(), "EN_CURSO", "CANCELADO");
		create(dentist, patient, template(dentist, "ORTODONCIA", "PROCEDURE_CONSENT"), cancelled, 422);
	}

	/** V23-10: a completed plan does not take new documents, even for a pending item. */
	@Test
	void v23_10_aCompletedPlanIsRejected() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID item = item(patient, dentist.id(), "COMPLETADO", "PENDIENTE");
		create(dentist, patient, template(dentist, "CONDUCTOS", "PROCEDURE_CONSENT"), item, 422);
	}

	/** V23-11: a cancelled plan does not take new documents. */
	@Test
	void v23_11_aCancelledPlanIsRejected() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID item = item(patient, dentist.id(), "CANCELADO", "PENDIENTE");
		create(dentist, patient, template(dentist, "ORTODONCIA", "PROCEDURE_CONSENT"), item, 422);
	}

	/** V23-12: a type that does not need an item is issued without one; with no history the document is shown as unlinked. */
	@Test
	void v23_12_generalTypesNeedNoItemAndNoHistoryMeansUnlinked() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		String general = template(dentist, "V23_OTHER", "OTHER");
		create(dentist, patient, general, null, 201);
		JsonNode row = list(dentist, patient, null, 200).get(0);
		assertThat(row.get("linkScope").asString()).isEqualTo("PATIENT");
		assertThat(row.get("recordId").isNull()).isTrue();
		assertThat(row.get("classification").asString()).isEqualTo("UNLINKED");
		assertThat(rejections(patient, "ITEM_REQUIRED")).isZero();
	}

	/** V23-13: the list of a procedure only has its documents, and an item of another patient cannot be asked for. */
	@Test
	void v23_13_theListOfAProcedureOnlyHasItsDocuments() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID other = patient(LocalDate.now().minusYears(40));
		UUID a = item(patient, dentist.id(), "PROPUESTO", "PENDIENTE");
		UUID b = item(patient, dentist.id(), "PROPUESTO", "PENDIENTE");
		UUID foreign = item(other, dentist.id(), "PROPUESTO", "PENDIENTE");
		String tpl = template(dentist, "V23_GENERAL", "PROCEDURE_CONSENT");
		JsonNode docA = create(dentist, patient, tpl, a, 201);
		create(dentist, patient, tpl, b, 201);
		create(dentist, patient, tpl, null, 201);
		JsonNode onlyA = list(dentist, patient, a, 200);
		assertThat(onlyA).hasSize(1);
		assertThat(onlyA.get(0).get("id").asString()).isEqualTo(docA.get("id").asString());
		assertThat(list(dentist, patient, null, 200)).hasSize(3);
		list(dentist, patient, foreign, 422);
	}

	/** V23-14: History and Plan show the same official document: same id, same SHA-256, and that SHA-256 is the PDF served. */
	@Test
	void v23_14_historyAndPlanShareOneOfficialFile() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID item = item(patient, dentist.id(), "PROPUESTO", "PENDIENTE");
		JsonNode doc = issuedWithItem(dentist, patient, template(dentist, "V23_GENERAL", "PROCEDURE_CONSENT"), item);
		String id = doc.get("id").asString();
		JsonNode fromHistory = list(dentist, patient, null, 200).get(0);
		JsonNode fromPlan = list(dentist, patient, item, 200).get(0);
		assertThat(fromHistory.get("id").asString()).isEqualTo(id).isEqualTo(fromPlan.get("id").asString());
		String sha = fromHistory.get("unsignedPdfSha256").asString();
		assertThat(fromPlan.get("unsignedPdfSha256").asString()).isEqualTo(sha);
		var started = dentist.client().get("/api/patient-documents/" + id + "/pdf?file=issued")
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted()).andReturn();
		byte[] pdf = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch(started))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
		assertThat(pdf).isNotEmpty();
		assertThat(sha256(pdf)).isEqualTo(sha);
		assertThat(jdbc.sql("SELECT count(*) FROM patient_document WHERE patient_id = :p").param("p", patient).query(Long.class).single())
				.isEqualTo(1);
		assertThat(fromHistory.get("participants")).isNotEmpty();
		assertThat(fromHistory.get("participants").get(0).has("documentNumber")).isFalse();
		JsonNode verify = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/verify", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(verify.toString()).doesNotContain("\"ok\":false");
	}

	/** V23-15: only the dentist reads and links documents; assistant and admin are refused. */
	@Test
	void v23_15_rolesAreRespected() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		Actor admin = actor("ADMIN");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID item = item(patient, dentist.id(), "PROPUESTO", "PENDIENTE");
		String tpl = template(dentist, "V23_GENERAL", "PROCEDURE_CONSENT");
		create(dentist, patient, tpl, item, 201);
		list(assistant, patient, null, 403);
		list(admin, patient, item, 403);
		create(assistant, patient, tpl, item, 403);
		create(admin, patient, tpl, item, 403);
		assertThat(list(dentist, patient, item, 200)).hasSize(1);
	}

	/** V23-16: the link policy is a closed configuration by template type. */
	@Test
	void v23_16_theLinkPolicyIsAControlledConfiguration() {
		var consent = DocumentLinkPolicy.ruleFor("EXODONCIA_X", "PROCEDURE_CONSENT");
		assertThat(consent.scope()).isEqualTo(DocumentLinkPolicy.Scope.TREATMENT_ITEM);
		assertThat(consent.itemRequired()).isFalse();
		assertThat(DocumentLinkPolicy.ruleFor("HIST", "HISTORY_FORM").scope()).isEqualTo(DocumentLinkPolicy.Scope.HISTORY);
		for (String general : new String[] { "OTHER", "COMPLEMENTARY_AUTH", "SPECIAL_PROFILE", null }) {
			assertThat(DocumentLinkPolicy.ruleFor("X", general).scope()).isEqualTo(DocumentLinkPolicy.Scope.PATIENT);
		}
		for (String code : new String[] { "CONDUCTOS", "ORTODONCIA" }) {
			var rule = DocumentLinkPolicy.ruleFor(code, "OTHER");
			assertThat(rule.itemRequired()).isTrue();
			assertThat(rule.scope()).isEqualTo(DocumentLinkPolicy.Scope.TREATMENT_ITEM);
		}
		assertThat(DocumentLinkPolicy.eligible("PENDIENTE", "PROPUESTO")).isTrue();
		assertThat(DocumentLinkPolicy.eligible("EN_CURSO", "EN_CURSO")).isTrue();
		assertThat(DocumentLinkPolicy.eligible("REALIZADO", "EN_CURSO")).isFalse();
		assertThat(DocumentLinkPolicy.eligible("PENDIENTE", "COMPLETADO")).isFalse();
		assertThat(DocumentLinkPolicy.eligible("PENDIENTE", "CANCELADO")).isFalse();
	}

	/** V23-17: a signed document keeps its relations and its file when the procedure is finished; history is not rewritten. */
	@Test
	void v23_17_signedDocumentsKeepTheirRelationsAndFile() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID item = item(patient, dentist.id(), "EN_CURSO", "EN_CURSO");
		JsonNode doc = issuedWithItem(dentist, patient, template(dentist, "V23_GENERAL", "PROCEDURE_CONSENT"), item);
		String id = doc.get("id").asString();
		String sha = list(dentist, patient, item, 200).get(0).get("unsignedPdfSha256").asString();
		// the procedure is finished and its plan closed: the document stays where it is
		jdbc.sql("UPDATE treatment_item SET status = 'REALIZADO' WHERE id = :i").param("i", item).update();
		JsonNode row = list(dentist, patient, item, 200).get(0);
		assertThat(row.get("id").asString()).isEqualTo(id);
		assertThat(row.get("unsignedPdfSha256").asString()).isEqualTo(sha);
		// and nobody can move an issued document to another procedure or take it off its history
		UUID other = item(patient, dentist.id(), "PROPUESTO", "PENDIENTE");
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET treatment_item_id = :o WHERE id = CAST(:d AS uuid)")
				.param("o", other).param("d", id).update()).isInstanceOf(Exception.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET record_id = NULL WHERE id = CAST(:d AS uuid)").param("d", id).update())
				.isInstanceOf(Exception.class);
		assertThat(list(dentist, patient, item, 200).get(0).get("classification").asString()).isEqualTo("TREATMENT_ITEM");
	}
}
