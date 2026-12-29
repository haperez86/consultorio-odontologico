package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** Issuance of documents from approved template versions. Synthetic data only. */
class DocumentIssuanceIntegrationTest extends DocumentTestSupport {

	@Test
	void issuingFreezesTheSnapshotRendersThePdfAndKeepsItsHash() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "ISS_BASIC", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(35));

		JsonNode draft = createDocument(dentist, patient, template, participants(patientParticipant()), 201);
		String id = draft.get("id").asString();
		assertThat(draft.get("status").asString()).isEqualTo("BORRADOR");
		// Known patient data is offered; the rest stays for the professional to fill.
		assertThat(draft.get("fieldValues").get("patient_name").asString()).isEqualTo("Paciente Sintetico");
		assertThat(draft.get("fieldValues").has("observations")).isFalse();

		// A required field left empty blocks issuing and names the field.
		dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Observaciones")));
		// Values are validated against the template: unknown fields, decisions and bad choices are refused.
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"nope\":\"x\"}}").andExpect(status().isBadRequest());
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"authorize_photos\":\"AUTHORIZE\"}}")
				.andExpect(status().isBadRequest());
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"anesthesia_choice\":\"OTRA\"}}")
				.andExpect(status().isBadRequest());
		// Dates: impossible calendar days and the printed dd/MM/yyyy form are refused; a real ISO date (leap day) is kept.
		for (String bad : new String[] { "2025-02-30", "2025-13-01", "2025-02-29", "30/02/2025", "12/03/2024" }) {
			dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"procedure_date\":\"" + bad + "\"}}")
					.andExpect(status().isBadRequest());
		}
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"procedure_date\":\"2024-02-29\"}}")
				.andExpect(status().isOk());
		dentist.client().put("/api/patient-documents/" + id + "/fields",
				"{\"values\":{\"observations\":\"Texto sintetico\",\"anesthesia_choice\":\"LOCAL\"}}").andExpect(status().isOk());

		byte[] preview = dentist.client().get("/api/patient-documents/" + id + "/preview").andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsByteArray();
		assertThat(new String(preview, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
		assertThat(statusOf(id)).isEqualTo("BORRADOR");

		JsonNode issued = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(issued.get("status").asString()).isEqualTo("PENDIENTE_FIRMA");
		String sha = issued.get("unsignedPdfSha256").asString();
		assertThat(jdbc.sql("SELECT f.sha256 FROM patient_document d JOIN stored_file f ON f.id = d.unsigned_pdf_file_id WHERE d.id = CAST(:id AS uuid)")
				.param("id", id).query(String.class).single()).isEqualTo(sha);

		// Frozen: neither the API nor the database accept changes to the issued content.
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"observations\":\"Otro\"}}").andExpect(status().isConflict());
		dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isConflict());
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET field_values = '{}'::jsonb WHERE id = CAST(:id AS uuid)").param("id", id).update())
				.hasMessageContaining("frozen");
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET unsigned_pdf_sha256 = :h WHERE id = CAST(:id AS uuid)")
				.param("h", "f".repeat(64)).param("id", id).update()).hasMessageContaining("frozen");

		// Trail and audit: identifiers only, never the typed content.
		assertThat(issued.get("events").size()).isEqualTo(2);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type IN ('DOCUMENT_CREATED', 'DOCUMENT_ISSUED') AND details->>'documentId' = :id")
				.param("id", id).query(Long.class).single()).isEqualTo(2L);
		assertThat(jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE details->>'documentId' = :id").param("id", id)
				.query(String.class).single()).doesNotContain("Texto sintetico", "Paciente Sintetico");
	}

	@Test
	void onlyApprovedCurrentVersionsInsideTheirValidityAreIssued() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(40));
		String template = approvedTemplate(dentist, "ISS_VALID", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");

		// A template that was never approved has nothing to issue.
		JsonNode draftOnly = upload(dentist, "ISS_DRAFT", com.sonrisa.documents.templates.TemplateApiIntegrationTest.syntheticDocx(""));
		createDocument(dentist, patient, draftOnly.get("templateId").asString(), participants(patientParticipant()), 422);

		// A draft whose version was replaced before issuing cannot be issued anymore.
		JsonNode stale = createDocument(dentist, patient, template, participants(patientParticipant()), 201);
		jdbc.sql("UPDATE document_template_version SET status = 'INACTIVE' WHERE template_id = CAST(:t AS uuid) AND status = 'CURRENT'")
				.param("t", template).update();
		dentist.client().put("/api/patient-documents/" + stale.get("id").asString() + "/fields", "{\"values\":{\"observations\":\"x\"}}")
				.andExpect(status().isOk());
		dentist.client().post("/api/patient-documents/" + stale.get("id").asString() + "/issue", "{}").andExpect(status().isConflict());
		jdbc.sql("UPDATE document_template_version SET status = 'CURRENT' WHERE template_id = CAST(:t AS uuid) AND approved_at IS NOT NULL")
				.param("t", template).update();

		// Outside its validity, or with the whole template off, nothing is issued.
		jdbc.sql("UPDATE document_template_version SET valid_until = CURRENT_DATE - 1 WHERE template_id = CAST(:t AS uuid)").param("t", template).update();
		createDocument(dentist, patient, template, participants(patientParticipant()), 422);
		jdbc.sql("UPDATE document_template_version SET valid_until = NULL WHERE template_id = CAST(:t AS uuid)").param("t", template).update();
		jdbc.sql("UPDATE document_template SET active = false WHERE id = CAST(:t AS uuid)").param("t", template).update();
		createDocument(dentist, patient, template, participants(patientParticipant()), 422);
		jdbc.sql("UPDATE document_template SET active = true WHERE id = CAST(:t AS uuid)").param("t", template).update();
		createDocument(dentist, patient, template, participants(patientParticipant()), 201);

		// The database itself refuses a document built on a version that is not in force.
		UUID inactive = jdbc.sql("SELECT id FROM document_template_version WHERE template_id = CAST(:t AS uuid)").param("t", template).query(UUID.class).single();
		jdbc.sql("UPDATE document_template_version SET status = 'INACTIVE' WHERE id = :id").param("id", inactive).update();
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO patient_document (id, patient_id, template_version_id, created_by) VALUES (:id, :p, :v, :u)")
				.param("id", UUID.randomUUID()).param("p", patient).param("v", inactive).param("u", dentist.id()).update())
				.hasMessageContaining("current template version");
	}

	@Test
	void theServiceMatrixDecidesWhichTemplatesFitWhenServicesAreDeclared() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient(LocalDate.now().minusYears(40));
		String inSet = approvedTemplate(dentist, "ISS_IN", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		String outside = approvedTemplate(dentist, "ISS_OUT", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID service = jdbc.sql("SELECT id FROM service WHERE active ORDER BY name_key LIMIT 1").query(UUID.class).single();
		jdbc.sql("UPDATE procedure_document_rule SET active = false WHERE active").update();
		dentist.client().post("/api/document-rules", "{\"serviceId\":\"" + service + "\",\"templateId\":\"" + inSet + "\",\"level\":\"REQUIRED\"}")
				.andExpect(status().isCreated());

		String declared = ",\"serviceIds\":[\"" + service + "\"]";
		dentist.client().post("/api/patient-documents", "{\"patientId\":\"" + patient + "\",\"templateId\":\"" + outside + "\","
				+ "\"participants\":" + participants(patientParticipant()) + declared + "}").andExpect(status().isUnprocessableEntity());
		dentist.client().post("/api/patient-documents", "{\"patientId\":\"" + patient + "\",\"templateId\":\"" + inSet + "\","
				+ "\"participants\":" + participants(patientParticipant()) + declared + "}").andExpect(status().isCreated());
		// Without declared services the dentist can still issue an ad-hoc document.
		createDocument(dentist, patient, outside, participants(patientParticipant()), 201);
	}

	@Test
	void theOfferedDocumentDateIsTheClinicsDayNotTheServers() throws Exception {
		Actor dentist = actor("DENTIST");
		String fields = """
				{"fields":[
				 {"key":"document_date","label":"Fecha","type":"DATE","required":false,"source":"MANUAL"}
				]}""";
		String template = approvedTemplate(dentist, "ISS_DATE", fields, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(35));
		String original = jdbc.sql("select timezone from clinic").query(String.class).single();
		// The server runs in UTC: pick a zone whose calendar day differs from the UTC one right now.
		ZoneId zone = ZoneId.of(OffsetDateTime.now(ZoneOffset.UTC).getHour() < 12 ? "Etc/GMT+12" : "Pacific/Kiritimati");
		jdbc.sql("update clinic set timezone = :zone").param("zone", zone.getId()).update();
		try {
			LocalDate before = LocalDate.now(zone);
			JsonNode draft = createDocument(dentist, patient, template, participants(patientParticipant()), 201);
			assertThat(LocalDate.parse(draft.get("fieldValues").get("document_date").asString()))
					.isBetween(before, LocalDate.now(zone));
		} finally {
			jdbc.sql("update clinic set timezone = :zone").param("zone", original).update();
		}
	}

	@Test
	void participantsComeFromTheTemplateAndNothingIsInvented() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID adult = patient(LocalDate.now().minusYears(40));
		String withWitness = approvedTemplate(dentist, "ISS_W", FIELDS_BASIC, SIGNERS_WITH_OPTIONAL_WITNESS, "DIENTE");
		String patientOnly = approvedTemplate(dentist, "ISS_P", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");

		// A role the template does not define is not accepted; in particular no witness is demanded or allowed on its own.
		createDocument(dentist, adult, patientOnly, participants(patientParticipant(), witnessParticipant()), 422);
		createDocument(dentist, adult, patientOnly, participants(dentistParticipant(dentist.id())), 422);
		// A required role cannot be left out; the optional witness can.
		createDocument(dentist, adult, withWitness, participants(witnessParticipant()), 422);
		JsonNode without = createDocument(dentist, adult, withWitness, participants(patientParticipant()), 201);
		assertThat(without.get("participants").size()).isEqualTo(1);
		JsonNode with = createDocument(dentist, adult, withWitness, participants(patientParticipant(), witnessParticipant()), 201);
		assertThat(with.get("participants").size()).isEqualTo(2);
		createDocument(dentist, adult, withWitness, participants(patientParticipant(), "{\"role\":\"WITNESS\"}"), 400);
		// Professionals must be real users able to sign.
		createDocument(dentist, adult, approvedTemplate(dentist, "ISS_D", FIELDS_BASIC, SIGNERS_PATIENT_DENTIST, "DIENTE"),
				participants(patientParticipant(), dentistParticipant(UUID.randomUUID())), 422);
		Actor assistant = actor("ASSISTANT");
		createDocument(dentist, adult, approvedTemplate(dentist, "ISS_D2", FIELDS_BASIC, SIGNERS_PATIENT_DENTIST, "DIENTE"),
				participants(patientParticipant(), dentistParticipant(assistant.id())), 422);
	}

	@Test
	void aMinorNeedsAnActiveRepresentativeOfTheirOwn() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "ISS_MINOR", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		UUID other = patient(LocalDate.now().minusYears(30));

		createDocument(dentist, child, template, participants(patientParticipant()), 422);
		String foreignRep = "{\"role\":\"LEGAL_REPRESENTATIVE\",\"representativeId\":\"" + representative(other) + "\"}";
		createDocument(dentist, child, template, participants(patientParticipant(), foreignRep), 422);
		String rep = "{\"role\":\"LEGAL_REPRESENTATIVE\",\"representativeId\":\"" + representative(child) + "\"}";
		JsonNode doc = createDocument(dentist, child, template, participants(patientParticipant(), rep), 201);
		for (JsonNode p : doc.get("participants")) {
			assertThat(p.get("required").asBoolean()).isEqualTo(p.get("role").asString().equals("LEGAL_REPRESENTATIVE"));
		}
		assertThat(doc.get("participants").toString()).contains("Madre");
	}

	@Test
	void permissionsAreEnforcedAndDocumentsEndOnlyThroughTheirRules() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "ISS_PERM", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(40));
		JsonNode draft = createDocument(dentist, patient, template, participants(patientParticipant()), 201);
		String id = draft.get("id").asString();

		for (String role : new String[] { "ASSISTANT", "ADMIN" }) {
			Actor other = actor(role);
			other.client().get("/api/patient-documents/" + id).andExpect(status().isForbidden());
			other.client().get("/api/patient-documents?patientId=" + patient).andExpect(status().isForbidden());
			other.client().post("/api/patient-documents", "{}").andExpect(status().isForbidden());
			other.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isForbidden());
			other.client().get("/api/patient-documents/" + id + "/preview").andExpect(status().isForbidden());
			other.client().post("/api/patient-documents/" + id + "/annul", "{\"reason\":\"motivo sintetico\"}").andExpect(status().isForbidden());
		}

		dentist.client().post("/api/patient-documents/" + id + "/expire", "{}").andExpect(status().isConflict());   // a draft does not expire
		dentist.client().post("/api/patient-documents/" + id + "/annul", "{\"reason\":\"no\"}").andExpect(status().isBadRequest());
		dentist.client().post("/api/patient-documents/" + id + "/annul", "{\"reason\":\"Error de captura sintetico\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ANULADO"));
		dentist.client().post("/api/patient-documents/" + id + "/annul", "{\"reason\":\"Error de captura sintetico\"}").andExpect(status().isConflict());
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"observations\":\"x\"}}").andExpect(status().isConflict());
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET status = 'BORRADOR' WHERE id = CAST(:id AS uuid)").param("id", id).update())
				.hasMessageContaining("annulled");

		// An open document can expire; it is then final.
		JsonNode issued = issued(dentist, patient, template, participants(patientParticipant()));
		String openId = issued.get("id").asString();
		dentist.client().post("/api/patient-documents/" + openId + "/expire", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EXPIRADO"));
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET status = 'PENDIENTE_FIRMA' WHERE id = CAST(:id AS uuid)").param("id", openId).update())
				.hasMessageContaining("not allowed");
		dentist.client().get("/api/patient-documents?patientId=" + patient).andExpect(status().isOk());
	}
}
