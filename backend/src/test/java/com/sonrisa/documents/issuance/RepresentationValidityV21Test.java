package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.sonrisa.documents.issuance.RepresentationGuard.Check;
import com.sonrisa.documents.issuance.RepresentationGuard.State;

import tools.jackson.databind.JsonNode;

/**
 * V21: a legal representative takes part in creating, issuing and signing a consent only while the representation is
 * valid, and validity is read from the database each time. Synthetic data only.
 */
class RepresentationValidityV21Test extends DocumentTestSupport {

	private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

	// ---- the pure rule ---------------------------------------------------------------------------------------------

	@Test
	void theRuleCoversEveryStateAndTheBoundaries() {
		assertThat(RepresentationGuard.evaluate(true, TODAY.minusDays(30), null, TODAY).state()).isEqualTo(State.VIGENTE);
		assertThat(RepresentationGuard.evaluate(true, TODAY.minusDays(30), TODAY.plusDays(5), TODAY).state()).isEqualTo(State.VIGENTE);
		assertThat(RepresentationGuard.evaluate(true, TODAY, TODAY, TODAY).state()).as("starts and ends today").isEqualTo(State.VIGENTE);
		assertThat(RepresentationGuard.evaluate(true, TODAY.plusDays(1), null, TODAY).state()).isEqualTo(State.NO_VIGENTE_AUN);
		assertThat(RepresentationGuard.evaluate(true, TODAY.minusDays(30), TODAY.minusDays(1), TODAY).state()).isEqualTo(State.VENCIDA);
		assertThat(RepresentationGuard.evaluate(false, TODAY.minusDays(30), null, TODAY).state()).isEqualTo(State.INACTIVA);
		assertThat(RepresentationGuard.evaluate(false, TODAY.minusDays(30), TODAY.minusDays(1), TODAY).state())
				.as("inactive wins over expired").isEqualTo(State.INACTIVA);
		assertThat(RepresentationGuard.evaluate(true, null, null, TODAY).state()).as("incomplete data is never valid").isEqualTo(State.NO_VIGENTE_AUN);
		Check open = RepresentationGuard.evaluate(true, TODAY.minusDays(1), null, TODAY);
		assertThat(open.valid()).isTrue();
		assertThat(open.openEnded()).isTrue();
		assertThat(RepresentationGuard.evaluate(true, TODAY.minusDays(30), TODAY.minusDays(1), TODAY).message()).contains("venció el 14/06/2026");
		assertThat(RepresentationGuard.evaluate(true, TODAY.plusDays(1), null, TODAY).message()).contains("desde el 16/06/2026");
	}

	// ---- helpers ---------------------------------------------------------------------------------------------------

	private void setValidity(UUID representative, String from, String until, boolean active) {
		jdbc.sql("UPDATE patient_representative SET valid_from = " + from + ", valid_until = " + until + ", active = :a WHERE id = :id")
				.param("a", active).param("id", representative).update();
	}

	private static String rep(UUID representative) {
		return "{\"role\":\"LEGAL_REPRESENTATIVE\",\"representativeId\":\"" + representative + "\"}";
	}

	private long audits(String type, String operation, UUID document) {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = :t AND details->>'operation' = :o AND details->>'documentId' = :d")
				.param("t", type).param("o", operation).param("d", document.toString()).query(Long.class).single();
	}

	private String statusOf(UUID document) {
		return jdbc.sql("SELECT status FROM patient_document WHERE id = :d").param("d", document).query(String.class).single();
	}

	private long evidenceCount(String document) {
		return jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", document).query(Long.class).single();
	}

	private String sign(Actor who, String documentId, String participantId, int expected) throws Exception {
		return who.client().post("/api/patient-documents/" + documentId + "/participants/" + participantId + "/sign",
				signBody(true, stroke(), "[{\"key\":\"authorize_photos\",\"decision\":\"AUTHORIZE\"}]"))
				.andExpect(status().is(expected)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	private String message(String body) {
		return JSON.readTree(body).get("detail").asString();
	}

	private JsonNode view(Actor who, String id) throws Exception {
		return JSON.readTree(who.client().get("/api/patient-documents/" + id).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}

	private static JsonNode participant(JsonNode doc, String role) {
		for (JsonNode p : doc.get("participants")) {
			if (p.get("role").asString().equals(role)) {
				return p;
			}
		}
		throw new AssertionError(role);
	}

	// ---- creation --------------------------------------------------------------------------------------------------

	@Test
	void aValidRepresentationIsAcceptedAndShownAsValid() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_OK", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		JsonNode doc = createDocument(dentist, child, template, participants(patientParticipant(), rep(representative(child))), 201);
		JsonNode r = participant(doc, "LEGAL_REPRESENTATIVE").get("representation");
		assertThat(r.get("state").asString()).isEqualTo("VIGENTE");
		assertThat(r.get("valid").asBoolean()).isTrue();
		assertThat(r.get("atSigning").asBoolean()).isFalse();
		assertThat(r.get("openEnded").asBoolean()).isTrue();
		assertThat(audits("DOCUMENT_REPRESENTATION_VALIDATED", "CREATE", UUID.fromString(doc.get("id").asString()))).isEqualTo(1L);
	}

	@Test
	void aFutureExpiredOrInactiveRepresentationCannotBeUsedToCreateADocument() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_CREATE", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));

		UUID future = representative(child);
		setValidity(future, "CURRENT_DATE + 3", "NULL", true);
		assertThat(message(createBody(dentist, child, template, future))).contains("aún no está vigente");

		UUID expired = representative(child);
		setValidity(expired, "CURRENT_DATE - 30", "CURRENT_DATE - 2", true);
		assertThat(message(createBody(dentist, child, template, expired))).contains("venció el");

		UUID inactive = representative(child);
		setValidity(inactive, "CURRENT_DATE - 30", "NULL", false);
		assertThat(message(createBody(dentist, child, template, inactive))).contains("inactiva");

		assertThat(jdbc.sql("SELECT count(*) FROM patient_document WHERE patient_id = :p").param("p", child).query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_REPRESENTATION_BLOCKED' AND outcome = 'FAILURE'"
				+ " AND details->>'operation' = 'CREATE' AND details->>'patientId' = :p").param("p", child.toString()).query(Long.class).single())
				.as("each blocked attempt is audited even though the request was rolled back").isEqualTo(3L);
	}

	private String createBody(Actor dentist, UUID patient, String template, UUID representative) throws Exception {
		String body = "{\"patientId\":\"" + patient + "\",\"templateId\":\"" + template + "\",\"participants\":"
				+ participants(patientParticipant(), rep(representative)) + "}";
		return dentist.client().post("/api/patient-documents", body).andExpect(status().isUnprocessableEntity()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
	}

	@Test
	void aRepresentativeOfAnotherPatientOrUnknownIsRejected() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_OTHER", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		UUID sibling = patient(LocalDate.now().minusYears(9));
		assertThat(message(createBody(dentist, child, template, representative(sibling)))).contains("registrado del paciente");
		assertThat(message(createBody(dentist, child, template, UUID.randomUUID()))).contains("registrado del paciente");
	}

	@Test
	void anAdultWithoutRepresentativeIsNotAffected() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_ADULT", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID adult = patient(LocalDate.now().minusYears(35));
		JsonNode doc = issued(dentist, adult, template, participants(patientParticipant()));
		sign(dentist, doc.get("id").asString(), participantId(doc, "PATIENT"), 200);
		assertThat(statusOf(UUID.fromString(doc.get("id").asString()))).isEqualTo("FIRMADO");
		assertThat(participant(doc, "PATIENT").get("representation").isNull()).isTrue();
	}

	// ---- issue -----------------------------------------------------------------------------------------------------

	@Test
	void theValidityIsCheckedAgainWhenIssuing() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_ISSUE", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		UUID representative = representative(child);
		JsonNode draft = createDocument(dentist, child, template, participants(patientParticipant(), rep(representative)), 201);
		String id = draft.get("id").asString();
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"observations\":\"Texto sintetico\"}}").andExpect(status().isOk());

		setValidity(representative, "CURRENT_DATE - 30", "CURRENT_DATE - 1", true);   // the representation lapses after the draft was created
		String blocked = dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isUnprocessableEntity())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(message(blocked)).contains("venció el");
		assertThat(statusOf(UUID.fromString(id))).as("nothing was issued").isEqualTo("BORRADOR");
		assertThat(audits("DOCUMENT_REPRESENTATION_BLOCKED", "ISSUE", UUID.fromString(id))).isEqualTo(1L);

		setValidity(representative, "CURRENT_DATE - 30", "CURRENT_DATE + 60", true);   // renewed: it can be issued
		JsonNode issued = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(issued.get("status").asString()).isEqualTo("PENDIENTE_FIRMA");
		assertThat(jdbc.sql("SELECT detail -> 'representations' -> 0 ->> 'state' FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type = 'ISSUED'")
				.param("d", id).query(String.class).single()).as("what was used is kept in the issue event").isEqualTo("VIGENTE");
	}

	// ---- signing ---------------------------------------------------------------------------------------------------

	@Test
	void anExpiredRepresentationCannotSignAndTheChangeBetweenIssueAndSignatureIsDetected() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_SIGN", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		UUID representative = representative(child);
		JsonNode doc = issued(dentist, child, template, participants(patientParticipant(), rep(representative)));
		String id = doc.get("id").asString();
		String repP = participantId(doc, "LEGAL_REPRESENTATIVE");

		setValidity(representative, "CURRENT_DATE - 30", "CURRENT_DATE - 1", true);
		assertThat(message(sign(dentist, id, repP, 422))).contains("venció el");
		assertThat(evidenceCount(id)).as("no signature was recorded").isZero();
		assertThat(participant(view(dentist, id), "LEGAL_REPRESENTATIVE").get("status").asString()).isEqualTo("PENDING");
		assertThat(participant(view(dentist, id), "LEGAL_REPRESENTATIVE").get("representation").get("state").asString())
				.as("the view is evaluated live, never from a stale value").isEqualTo("VENCIDA");
		assertThat(audits("DOCUMENT_REPRESENTATION_BLOCKED", "SIGN", UUID.fromString(id))).isEqualTo(1L);

		setValidity(representative, "CURRENT_DATE - 30", "NULL", false);   // deactivated
		assertThat(message(sign(dentist, id, repP, 422))).contains("inactiva");
		setValidity(representative, "CURRENT_DATE + 2", "NULL", true);   // not valid yet
		assertThat(message(sign(dentist, id, repP, 422))).contains("aún no está vigente");

		setValidity(representative, "CURRENT_DATE - 30", "CURRENT_DATE + 10", true);
		sign(dentist, id, repP, 200);
		assertThat(evidenceCount(id)).isEqualTo(1L);
		String detail = jdbc.sql("SELECT verification_detail -> 'representation' ->> 'state' FROM signature_evidence WHERE document_id = CAST(:d AS uuid)")
				.param("d", id).query(String.class).single();
		assertThat(detail).as("the representation used is kept as evidence").isEqualTo("VIGENTE");
		JsonNode signed = participant(view(dentist, id), "LEGAL_REPRESENTATIVE").get("representation");
		assertThat(signed.get("atSigning").asBoolean()).isTrue();
		assertThat(signed.get("validUntil").asString()).isEqualTo(jdbc.sql("SELECT (CURRENT_DATE + 10)::text").query(String.class).single());
		assertThat(audits("DOCUMENT_REPRESENTATION_VALIDATED", "SIGN", UUID.fromString(id))).isEqualTo(1L);
	}

	@Test
	void aSignatureGivenWhileValidSurvivesTheLaterExpiryAndTheDocumentCanBeClosed() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_LATER", FIELDS_BASIC, SIGNERS_WITH_OPTIONAL_WITNESS, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		UUID representative = representative(child);
		JsonNode doc = issued(dentist, child, template, participants(patientParticipant(), rep(representative), witnessParticipant()));
		String id = doc.get("id").asString();
		sign(dentist, id, participantId(doc, "LEGAL_REPRESENTATIVE"), 200);

		setValidity(representative, "CURRENT_DATE - 30", "CURRENT_DATE - 1", true);   // lapses after the signature
		dentist.client().post("/api/patient-documents/" + id + "/complete", "{}").andExpect(status().isOk());
		assertThat(statusOf(UUID.fromString(id))).isEqualTo("FIRMADO");
		assertThat(participant(view(dentist, id), "LEGAL_REPRESENTATIVE").get("representation").get("state").asString())
				.as("the view shows what held at signing, not the later expiry").isEqualTo("VIGENTE");
	}

	@Test
	void theSigningLinkOfAnInvalidRepresentativeIsNotCreated() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_LINK", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		UUID representative = representative(child);
		JsonNode doc = issued(dentist, child, template, participants(patientParticipant(), rep(representative)));
		String id = doc.get("id").asString();
		String repP = participantId(doc, "LEGAL_REPRESENTATIVE");

		setValidity(representative, "CURRENT_DATE - 30", "CURRENT_DATE - 1", true);
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + repP + "/signing-link", "{}").andExpect(status().isUnprocessableEntity());
		assertThat(jdbc.sql("SELECT count(*) FROM signing_link WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Long.class).single()).isZero();
		setValidity(representative, "CURRENT_DATE - 30", "NULL", true);
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + repP + "/signing-link", "{}").andExpect(status().isCreated());
	}

	// ---- history ---------------------------------------------------------------------------------------------------

	@Test
	void theRuleOnlyLooksForwardAndLeavesSignedDocumentsUntouched() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_HIST", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		UUID representative = representative(child);
		JsonNode doc = issued(dentist, child, template, participants(patientParticipant(), rep(representative)));
		String id = doc.get("id").asString();
		sign(dentist, id, participantId(doc, "LEGAL_REPRESENTATIVE"), 200);
		dentist.client().post("/api/patient-documents/" + id + "/complete", "{}").andExpect(status().isOk());
		String finalSha = jdbc.sql("SELECT final_pdf_sha256 FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", id).query(String.class).single();

		setValidity(representative, "CURRENT_DATE - 30", "CURRENT_DATE - 5", false);   // later the representation is deactivated and expired
		JsonNode again = view(dentist, id);
		assertThat(again.get("status").asString()).isEqualTo("FIRMADO");
		assertThat(again.get("finalPdfSha256").asString()).isEqualTo(finalSha);
		dentist.client().post("/api/patient-documents/" + id + "/verify", "{}").andExpect(status().isOk());
	}

	@Test
	void aRepresentativeSignatureMadeBeforeV21HasNoRepresentationEvidenceAndIsNotJudgedAgain() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V21_LEGACY", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		UUID representative = representative(child);
		JsonNode doc = issued(dentist, child, template, participants(patientParticipant(), rep(representative)));
		String id = doc.get("id").asString();
		String repP = participantId(doc, "LEGAL_REPRESENTATIVE");
		// A signature recorded the way versions before V21 did: no "representation" key in the verification detail.
		jdbc.sql("""
				INSERT INTO signature_evidence (id, document_id, participant_id, method, acting_as, signer_name, identity_verification,
				                                verification_detail, read_complete, accepted_statements, document_sha256)
				SELECT gen_random_uuid(), d.id, CAST(:p AS uuid), 'IN_PERSON', 'REPRESENTATIVE', 'Representante Sintetico', 'STAFF_ID_CHECK',
				       '{}'::jsonb, true, '["READ_COMPLETE","EXPRESS_ACCEPTANCE"]'::jsonb, d.unsigned_pdf_sha256
				  FROM patient_document d WHERE d.id = CAST(:d AS uuid)""").param("p", repP).param("d", id).update();
		jdbc.sql("UPDATE document_participant SET status = 'SIGNED', decided_at = now() WHERE id = CAST(:p AS uuid)").param("p", repP).update();
		setValidity(representative, "CURRENT_DATE - 30", "CURRENT_DATE - 5", false);   // would be invalid today
		JsonNode shown = participant(view(dentist, id), "LEGAL_REPRESENTATIVE");
		assertThat(shown.get("status").asString()).isEqualTo("SIGNED");
		assertThat(shown.get("representation").isNull()).as("no validity is invented for an old signature").isTrue();
	}
}
