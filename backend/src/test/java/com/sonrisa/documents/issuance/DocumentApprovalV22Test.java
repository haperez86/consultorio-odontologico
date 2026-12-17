package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.sonrisa.documents.professional.ProfessionalLookup.Status;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.support.SyntheticProfessionalConfig;

import tools.jackson.databind.JsonNode;

/** V22: the responsible dentist approves the exact issued document before anyone can sign it. Synthetic data only. */
class DocumentApprovalV22Test extends DocumentTestSupport {

	@Autowired
	private SonrisaProperties properties;

	@Autowired
	private DocumentApprovalService approvals;

	@AfterEach
	void reset() {
		SyntheticProfessionalConfig.reset();
	}

	private record Case(Actor dentist, UUID patient, String id, String patientP, JsonNode doc) {
	}

	private Case pending(String code) throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, code, FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(35));
		JsonNode doc = issuedPendingReview(dentist, patient, template, participants(patientParticipant()));
		return new Case(dentist, patient, doc.get("id").asString(), participantId(doc, "PATIENT"), doc);
	}

	private String approvalPost(Actor who, String id, String action, String body, int expected) throws Exception {
		return who.client().post("/api/patient-documents/" + id + "/approval/" + action, body).andExpect(status().is(expected)).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	private String sign(Case c, int expected) throws Exception {
		return c.dentist().client().post("/api/patient-documents/" + c.id() + "/participants/" + c.patientP() + "/sign",
				signBody(true, stroke(), AUTHORIZE_PHOTOS)).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
	}

	private long audits(String type, String id) {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = :t AND details->>'documentId' = :d").param("t", type).param("d", id)
				.query(Long.class).single();
	}

	private Path pdfPath(String id) {
		UUID file = jdbc.sql("SELECT unsigned_pdf_file_id FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", id).query(UUID.class).single();
		UUID key = jdbc.sql("SELECT storage_key FROM stored_file WHERE id = :i").param("i", file).query(UUID.class).single();
		return Path.of(properties.storage().root()).toAbsolutePath().normalize().resolve(key.toString().substring(0, 2)).resolve(key.toString());
	}

	// ---- 1. valid approval, evidence ---------------------------------------------------------------------------------

	@Test
	void theResponsibleDentistApprovesAndTheEvidenceIsFrozenWithTheRealHashes() throws Exception {
		Case c = pending("V22_OK");
		assertThat(approval(c.dentist(), c.id()).get("state").asString()).isEqualTo("PENDING_REVIEW");
		assertThat(approval(c.dentist(), c.id()).get("signingEnabled").asBoolean()).isFalse();
		assertThat(approval(c.dentist(), c.id()).get("checklist").size()).isEqualTo(12);

		JsonNode ok = JSON.readTree(approvalPost(c.dentist(), c.id(), "approve", checklist(), 200));
		assertThat(ok.get("state").asString()).isEqualTo("APPROVED");
		assertThat(ok.get("signingEnabled").asBoolean()).isTrue();
		JsonNode evidence = ok.get("current").get("evidence");
		assertThat(evidence.get("filledPdfSha256").asString()).isEqualTo(c.doc().get("unsignedPdfSha256").asString());
		assertThat(evidence.get("fingerprint").asString()).hasSize(64);
		assertThat(evidence.get("clinicTimeZone").asString()).isNotBlank();
		assertThat(evidence.get("patientId").asString()).isEqualTo(c.patient().toString());
		assertThat(evidence.get("documentId").asString()).isEqualTo(c.id());
		assertThat(evidence.get("templateVersionNo").asInt()).isPositive();
		assertThat(ok.get("current").get("checklist").size()).isEqualTo(12);
		assertThat(audits("DOCUMENT_APPROVED", c.id())).isEqualTo(1L);
		sign(c, 200);
		assertThat(statusOf(c.id())).isEqualTo("FIRMADO");
	}

	@Test
	void aSignedDocumentDoesNotShowTheReviewGateAsFailed() throws Exception {
		Case c = pending("V22_SIGNED_VIEW");
		approvalPost(c.dentist(), c.id(), "approve", checklist(), 200);
		sign(c, 200);
		JsonNode view = approval(c.dentist(), c.id());
		assertThat(view.get("state").asString()).isEqualTo("APPROVED");
		JsonNode state = null;
		for (JsonNode check : view.get("automaticChecks")) {
			if ("STATE".equals(check.get("code").asString())) {
				state = check;
			}
		}
		assertThat(state).isNotNull();
		// The gate only matters while the document waits for review; afterwards it must not read as a failure.
		assertThat(state.get("passed").asBoolean()).isTrue();
		assertThat(state.get("detail").asString()).contains("firma");
		// Nobody can decide anymore on a signed document.
		assertThat(view.get("canDecide").asBoolean()).isFalse();
	}

	// ---- 2..5. who may approve ---------------------------------------------------------------------------------------

	@Test
	void adminAssistantAndAnotherDentistCannotApprove() throws Exception {
		Case c = pending("V22_WHO");
		approvalPost(actor("ADMIN"), c.id(), "approve", checklist(), 403);
		approvalPost(actor("ASSISTANT"), c.id(), "approve", checklist(), 403);
		approvalPost(actor("ASSISTANT"), c.id(), "return", "{\"reason\":\"No me corresponde\"}", 403);
		approvalPost(actor("DENTIST"), c.id(), "approve", checklist(), 422);   // a dentist, but not this document's
		approvalPost(actor("DENTIST"), c.id(), "return", "{\"reason\":\"No me corresponde\"}", 422);
		assertThat(approval(c.dentist(), c.id()).get("state").asString()).isEqualTo("PENDING_REVIEW");
		assertThat(audits("DOCUMENT_APPROVED", c.id())).isZero();
	}

	@Test
	void aDentistWithoutAVerifiedProfessionalLinkCannotApprove() throws Exception {
		Case c = pending("V22_LINK");
		SyntheticProfessionalConfig.block(c.dentist().id(), Status.NOT_LINKED);
		String refusal = approvalPost(c.dentist(), c.id(), "approve", checklist(), 422);
		assertThat(refusal).contains("perfil profesional");
		assertThat(approval(c.dentist(), c.id()).get("canDecide").asBoolean()).isFalse();
		assertThat(audits("DOCUMENT_APPROVED", c.id())).isZero();
	}

	@Test
	void aDocumentOfAnotherPatientAndDentistIsNotReachableForApproval() throws Exception {
		Case mine = pending("V22_MINE");
		Case other = pending("V22_OTHER");
		approvalPost(mine.dentist(), other.id(), "approve", checklist(), 422);
		approvalPost(mine.dentist(), UUID.randomUUID().toString(), "approve", checklist(), 404);
		approvalPost(other.dentist(), other.id(), "approve", checklist(), 200);
		JsonNode event = JSON.readTree(jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'DOCUMENT_APPROVED' AND details->>'documentId' = :d")
				.param("d", other.id()).query(String.class).single());
		assertThat(event.get("patientId").asString()).isEqualTo(other.patient().toString()).isNotEqualTo(mine.patient().toString());
	}

	// ---- 6..8. checklist, hashes, reasons ----------------------------------------------------------------------------

	@Test
	void anIncompleteChecklistIsRefusedAndNothingIsAnsweredByTheSystem() throws Exception {
		Case c = pending("V22_CHK");
		approvalPost(c.dentist(), c.id(), "approve", "{\"checklist\":{}}", 422);
		approvalPost(c.dentist(), c.id(), "approve", "{}", 422);
		approvalPost(c.dentist(), c.id(), "approve", checklist("PDF_REVIEWED"), 422);
		approvalPost(c.dentist(), c.id(), "approve", checklist("PATIENT_IDENTITY", "CLINICAL_SELECTIONS"), 422);
		assertThat(approval(c.dentist(), c.id()).get("state").asString()).isEqualTo("PENDING_REVIEW");
		assertThat(audits("DOCUMENT_APPROVED", c.id())).isZero();
		sign(c, 409);
	}

	@Test
	void anApprovalWithoutAVerifiablePdfIsRefused() throws Exception {
		Case c = pending("V22_HASH");
		Path path = pdfPath(c.id());
		byte[] good = Files.readAllBytes(path);
		byte[] bad = good.clone();
		bad[bad.length / 2] ^= 0x01;
		Files.write(path, bad, StandardOpenOption.TRUNCATE_EXISTING);
		try {
			String refusal = approvalPost(c.dentist(), c.id(), "approve", checklist(), 422);
			assertThat(refusal).contains("PDF");
			assertThat(approval(c.dentist(), c.id()).get("automaticChecks").toString()).contains("\"passed\":false");
		}
		finally {
			Files.write(path, good);
		}
		approvalPost(c.dentist(), c.id(), "approve", checklist(), 200);
	}

	@Test
	void returningForCorrectionNeedsAReasonAndBlocksSigning() throws Exception {
		Case c = pending("V22_RET");
		approvalPost(c.dentist(), c.id(), "return", "{}", 400);
		approvalPost(c.dentist(), c.id(), "return", "{\"reason\":\"  \"}", 400);
		approvalPost(c.dentist(), c.id(), "return", "{\"reason\":\"abc\"}", 400);
		JsonNode returned = JSON.readTree(approvalPost(c.dentist(), c.id(), "return", "{\"reason\":\"Falta confirmar la selección clínica\"}", 200));
		assertThat(returned.get("state").asString()).isEqualTo("REQUIRES_CORRECTION");
		assertThat(returned.get("current").get("reason").asString()).isEqualTo("Falta confirmar la selección clínica");
		assertThat(audits("DOCUMENT_CORRECTION_REQUESTED", c.id())).isEqualTo(1L);
		sign(c, 409);
		assertThat(statusOf(c.id())).isEqualTo("PENDIENTE_FIRMA");
	}

	// ---- 9..12, 14, 15. invalidation and new approval ----------------------------------------------------------------

	@Test
	void theIssuedContentCannotBeChangedAfterApprovalAndTheDatabaseKeepsItFrozen() throws Exception {
		Case c = pending("V22_FROZEN");
		approve(c.dentist(), c.id());
		// Content and clinical values of an issued document are frozen (V14): a change is refused, so the approval keeps describing what is signed.
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET field_values = '{\"observations\":\"otro\"}'::jsonb WHERE id = CAST(:d AS uuid)")
				.param("d", c.id()).update()).isInstanceOf(RuntimeException.class);
		c.dentist().client().put("/api/patient-documents/" + c.id() + "/fields", "{\"values\":{\"observations\":\"otro\"}}").andExpect(status().isConflict());
		assertThat(approval(c.dentist(), c.id()).get("state").asString()).isEqualTo("APPROVED");
	}

	@Test
	void participantsAreFixedByTheDatabaseOnceIssuedSoTheApprovedListCannotDrift() throws Exception {
		Case c = pending("V22_PARTS");
		approve(c.dentist(), c.id());
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_participant SET full_name = 'Otra Persona Sintetica' WHERE id = CAST(:p AS uuid)")
				.param("p", c.patientP()).update()).isInstanceOf(RuntimeException.class).hasMessageContaining("fixed once the document is issued");
		assertThat(approval(c.dentist(), c.id()).get("state").asString()).isEqualTo("APPROVED");
	}

	@Test
	void aChangeOfTheLegalRepresentativeInvalidatesTheApproval() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "V22_REP", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		UUID representative = representative(child);
		JsonNode doc = issuedPendingReview(dentist, child, template,
				participants(patientParticipant(), "{\"role\":\"LEGAL_REPRESENTATIVE\",\"representativeId\":\"" + representative + "\"}"));
		String id = doc.get("id").asString();
		approve(dentist, id);
		assertThat(approval(dentist, id).get("state").asString()).isEqualTo("APPROVED");

		jdbc.sql("UPDATE patient_representative SET full_name = 'Representante Distinto' WHERE id = :r").param("r", representative).update();
		JsonNode stale = approval(dentist, id);
		assertThat(stale.get("state").asString()).isEqualTo("INVALIDATED");
		assertThat(stale.get("changed").toString()).contains("legalRepresentatives");
		assertThat(stale.get("signingEnabled").asBoolean()).isFalse();
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + participantId(doc, "LEGAL_REPRESENTATIVE") + "/signing-link", "{}")
				.andExpect(status().isConflict());
		assertThat(audits("DOCUMENT_APPROVAL_INVALIDATED", id)).isEqualTo(1L);

		// a new review of what the document is now: the old approval is never reused and the earlier events stay
		String first = JSON.readTree(approvalPost(dentist, id, "approve", checklist(), 200)).get("current").get("evidence").get("fingerprint").asString();
		JsonNode renewed = approval(dentist, id);
		assertThat(renewed.get("state").asString()).isEqualTo("APPROVED");
		assertThat(audits("DOCUMENT_APPROVED", id)).isEqualTo(2L);
		assertThat(first).hasSize(64);
		assertThat(jdbc.sql("SELECT count(DISTINCT details->>'fingerprint') FROM audit_event WHERE event_type = 'DOCUMENT_APPROVED' AND details->>'documentId' = :d")
				.param("d", id).query(Long.class).single()).as("the second approval covers different content").isEqualTo(2L);
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + participantId(doc, "LEGAL_REPRESENTATIVE") + "/signing-link", "{}")
				.andExpect(status().isCreated());
	}

	@Test
	void signingWithADifferentPdfThanTheApprovedOneIsBlocked() throws Exception {
		Case c = pending("V22_BYTES");
		approve(c.dentist(), c.id());
		Path path = pdfPath(c.id());
		byte[] good = Files.readAllBytes(path);
		byte[] bad = good.clone();
		bad[bad.length / 2] ^= 0x01;
		Files.write(path, bad, StandardOpenOption.TRUNCATE_EXISTING);
		try {
			sign(c, 409);
			assertThat(audits("DOCUMENT_APPROVAL_INVALIDATED", c.id())).isEqualTo(1L);
		}
		finally {
			Files.write(path, good);
		}
		assertThat(statusOf(c.id())).isEqualTo("PENDIENTE_FIRMA");
		approve(c.dentist(), c.id());   // PDF restored: a new review is needed anyway and then it works
		sign(c, 200);
	}

	// ---- 13, 16, 17. signing without approval, history, historical documents ----------------------------------------

	@Test
	void nobodySignsOrGetsALinkBeforeTheApproval() throws Exception {
		Case c = pending("V22_GATE");
		sign(c, 409);
		c.dentist().client().post("/api/patient-documents/" + c.id() + "/participants/" + c.patientP() + "/signing-link", "{}")
				.andExpect(status().isConflict());
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", c.id()).query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM signing_link WHERE document_id = CAST(:d AS uuid)").param("d", c.id()).query(Long.class).single()).isZero();
		assertThat(audits("DOCUMENT_SIGNING_BLOCKED", c.id())).isPositive();
	}

	@Test
	void everyStepIsKeptAndHistoricalEventsCannotBeChanged() throws Exception {
		Case c = pending("V22_HIST");
		approvalPost(c.dentist(), c.id(), "return", "{\"reason\":\"Primera devolución\"}", 200);
		approve(c.dentist(), c.id());
		// an approved document is not returned to change its content: correction is annul + issue again
		approvalPost(c.dentist(), c.id(), "return", "{\"reason\":\"Segunda devolución\"}", 409);
		approvalPost(c.dentist(), c.id(), "return", "{\"reason\":\"Tercera devolución\"}", 409);

		JsonNode history = JSON.readTree(c.dentist().client().get("/api/patient-documents/" + c.id() + "/approval/history").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		List<String> types = new ArrayList<>();
		history.forEach(e -> types.add(e.get("type").asString()));
		assertThat(types).containsExactly("DOCUMENT_REVIEW_REQUESTED", "DOCUMENT_CORRECTION_REQUESTED", "DOCUMENT_APPROVED");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM audit_event WHERE details->>'documentId' = :d").param("d", c.id()).update())
				.isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE audit_event SET outcome = 'FAILURE' WHERE details->>'documentId' = :d").param("d", c.id()).update())
				.isInstanceOf(RuntimeException.class);
		assertThat(approval(c.dentist(), c.id()).get("state").asString()).isEqualTo("APPROVED");
	}

	@Test
	void documentsIssuedBeforeV22AreNeverBlocked() throws Exception {
		Case c = pending("V22_LEGACY");
		// A document without the review mark is historical: the gate lets it through and its approval view says so.
		var historical = new DocumentRepository.DocRow(UUID.randomUUID(), c.patient(), null, null, null, UUID.randomUUID(), null, "PENDIENTE_FIRMA",
				"{}", c.dentist().id(), java.time.OffsetDateTime.now(), c.dentist().id(), java.time.OffsetDateTime.now(), UUID.randomUUID(), "0".repeat(64),
				null, null, null, null, null);
		approvals.requireApprovedForSigning(historical, c.dentist().id(), c.dentist().email());
		assertThatThrownBy(() -> approvals.requireApprovedForSigning(new DocumentRepository.DocRow(UUID.fromString(c.id()), c.patient(), null, null, null,
				UUID.randomUUID(), null, "PENDIENTE_FIRMA", "{}", c.dentist().id(), java.time.OffsetDateTime.now(), c.dentist().id(),
				java.time.OffsetDateTime.now(), UUID.randomUUID(), "0".repeat(64), null, null, null, null, null), c.dentist().id(), c.dentist().email()))
				.isInstanceOf(ApiException.class);
	}
}
