package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

import tools.jackson.databind.JsonNode;

/** In-person signing, evidence, decisions, rejection and the guarantees of a signed document. Synthetic data only. */
class DocumentSigningIntegrationTest extends DocumentTestSupport {

	@Autowired
	private SigningService signingService;

	private String sign(Actor who, String documentId, String participantId, String body, int expected) throws Exception {
		return who.client().post("/api/patient-documents/" + documentId + "/participants/" + participantId + "/sign", body)
				.andExpect(status().is(expected)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	@Test
	void inPersonSigningRecordsEvidenceDecisionsAndProducesTheSignedPdf() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor otherDentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "SIG_FULL", FIELDS_BASIC, SIGNERS_PATIENT_DENTIST, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(35));
		JsonNode doc = issued(dentist, patient, template, participants(patientParticipant(), dentistParticipant(dentist.id())));
		String id = doc.get("id").asString();
		String patientP = participantId(doc, "PATIENT");
		String dentistP = participantId(doc, "DENTIST");

		// Everything the signer must declare is checked before anything is recorded.
		sign(dentist, id, patientP, signBody(false, null, AUTHORIZE_PHOTOS), 422);
		sign(dentist, id, patientP, "{\"identityChecked\":true,\"readComplete\":false,\"acceptedStatements\":[\"READ_COMPLETE\",\"EXPRESS_ACCEPTANCE\"],\"decisions\":" + AUTHORIZE_PHOTOS + "}", 422);
		sign(dentist, id, patientP, "{\"identityChecked\":true,\"readComplete\":true,\"acceptedStatements\":[\"READ_COMPLETE\"],\"decisions\":" + AUTHORIZE_PHOTOS + "}", 422);
		sign(dentist, id, patientP, signBody(true, null, "[]"), 422);   // no default answer to AUTORIZO / NO AUTORIZO
		sign(dentist, id, patientP, signBody(true, null, "[{\"key\":\"other\",\"decision\":\"AUTHORIZE\"}]"), 422);
		sign(dentist, id, patientP, signBody(true, "no-es-base64!!", AUTHORIZE_PHOTOS), 422);
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Long.class).single()).isZero();

		JsonNode first = JSON.readTree(sign(dentist, id, patientP, signBody(true, stroke(), AUTHORIZE_PHOTOS), 200));
		assertThat(first.get("documentStatus").asString()).isEqualTo("PARCIALMENTE_FIRMADO");
		// A participant never signs twice, and the professional signs only with their own session.
		sign(dentist, id, patientP, signBody(true, stroke(), AUTHORIZE_PHOTOS), 409);
		sign(otherDentist, id, dentistP, signBody(false, null, "[]"), 403);
		JsonNode last = JSON.readTree(sign(dentist, id, dentistP, signBody(false, null, "[]"), 200));
		assertThat(last.get("documentStatus").asString()).isEqualTo("FIRMADO");

		JsonNode signed = JSON.readTree(dentist.client().get("/api/patient-documents/" + id).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(signed.get("status").asString()).isEqualTo("FIRMADO");
		assertThat(signed.get("finalPdfSha256").asString()).hasSize(64).isNotEqualTo(signed.get("unsignedPdfSha256").asString());
		assertThat(signed.get("decisions").size()).isEqualTo(1);
		assertThat(signed.get("decisions").get(0).get("decision").asString()).isEqualTo("AUTHORIZE");

		// Evidence points at the PDF that was issued, and the final PDF is a stored, hash-verified file.
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence e JOIN patient_document d ON d.id = e.document_id WHERE d.id = CAST(:d AS uuid) AND e.document_sha256 = d.unsigned_pdf_sha256")
				.param("d", id).query(Long.class).single()).isEqualTo(2L);
		assertThat(jdbc.sql("SELECT method || ':' || identity_verification FROM signature_evidence WHERE participant_id = CAST(:p AS uuid)")
				.param("p", patientP).query(String.class).single()).isEqualTo("IN_PERSON:STAFF_ID_CHECK");
		assertThat(jdbc.sql("SELECT identity_verification FROM signature_evidence WHERE participant_id = CAST(:p AS uuid)")
				.param("p", dentistP).query(String.class).single()).isEqualTo("AUTHENTICATED_USER");
		assertThat(jdbc.sql("SELECT f.sha256 FROM patient_document d JOIN stored_file f ON f.id = d.final_pdf_file_id WHERE d.id = CAST(:d AS uuid)")
				.param("d", id).query(String.class).single()).isEqualTo(signed.get("finalPdfSha256").asString());

		// A signed document and its evidence cannot be rewritten, replaced or reopened.
		assertThatThrownBy(() -> jdbc.sql("UPDATE signature_evidence SET signer_name = 'otro' WHERE document_id = CAST(:d AS uuid)").param("d", id).update())
				.hasMessageContaining("append");
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET final_pdf_sha256 = :h WHERE id = CAST(:d AS uuid)")
				.param("h", "e".repeat(64)).param("d", id).update()).hasMessageContaining("cannot be replaced");
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_participant SET status = 'PENDING', decided_at = NULL WHERE id = CAST(:p AS uuid)").param("p", patientP).update())
				.hasMessageContaining("cannot be changed");
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"observations\":\"x\"}}").andExpect(status().isConflict());
		sign(dentist, id, patientP, signBody(true, stroke(), AUTHORIZE_PHOTOS), 409);

		// Audit: one entry per signature and one for the completion, with identifiers only.
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_SIGNED' AND details->>'documentId' = :d").param("d", id).query(Long.class).single()).isEqualTo(2L);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_COMPLETED' AND details->>'documentId' = :d").param("d", id).query(Long.class).single()).isEqualTo(1L);

		// An authorization is revoked with a new record that replaces the old one; nothing is edited.
		dentist.client().post("/api/patient-documents/" + id + "/decisions/authorize_photos/revoke", "{\"reason\":\"no\"}").andExpect(status().isBadRequest());
		JsonNode revoked = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/decisions/authorize_photos/revoke",
				"{\"reason\":\"El paciente retira su autorizacion\"}").andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(revoked.get("decisions").size()).isEqualTo(2);
		long inForce = 0;
		for (JsonNode d : revoked.get("decisions")) {
			inForce += d.get("inForce").asBoolean() ? 1 : 0;
			if (d.get("inForce").asBoolean()) {
				assertThat(d.get("decision").asString()).isEqualTo("DENY");
			}
		}
		assertThat(inForce).isEqualTo(1L);
		dentist.client().post("/api/patient-documents/" + id + "/decisions/authorize_photos/revoke", "{\"reason\":\"Segundo intento\"}").andExpect(status().isConflict());

		// A signed document can still be annulled, leaving every PDF and every record in place.
		dentist.client().post("/api/patient-documents/" + id + "/annul", "{\"reason\":\"Documento emitido por error sintetico\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ANULADO"));
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Long.class).single()).isEqualTo(2L);
		assertThat(jdbc.sql("SELECT final_pdf_sha256 FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", id).query(String.class).single())
				.isEqualTo(signed.get("finalPdfSha256").asString());
	}

	@Test
	void anOptionalParticipantDoesNotBlockTheDocumentButCanBeWaitedFor() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "SIG_OPT", FIELDS_BASIC, SIGNERS_WITH_OPTIONAL_WITNESS, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(35));
		JsonNode doc = issued(dentist, patient, template, participants(patientParticipant(), witnessParticipant()));
		String id = doc.get("id").asString();

		// Required signatures are in, the optional witness is still pending: the document waits and can be closed explicitly.
		assertThat(JSON.readTree(sign(dentist, id, participantId(doc, "PATIENT"), signBody(true, stroke(), AUTHORIZE_PHOTOS), 200)).get("documentStatus").asString())
				.isEqualTo("PARCIALMENTE_FIRMADO");
		dentist.client().post("/api/patient-documents/" + id + "/complete", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FIRMADO"));
		sign(dentist, id, participantId(doc, "WITNESS"), signBody(true, null, "[]"), 409);
		assertThat(jdbc.sql("SELECT status FROM document_participant WHERE id = CAST(:p AS uuid)").param("p", participantId(doc, "WITNESS")).query(String.class).single())
				.isEqualTo("PENDING");

		// With the witness signing first, the document completes by itself.
		JsonNode second = issued(dentist, patient, template, participants(patientParticipant(), witnessParticipant()));
		String id2 = second.get("id").asString();
		sign(dentist, id2, participantId(second, "WITNESS"), signBody(true, stroke(), "[]"), 200);
		dentist.client().post("/api/patient-documents/" + id2 + "/complete", "{}").andExpect(status().isConflict());   // required one is missing
		assertThat(JSON.readTree(sign(dentist, id2, participantId(second, "PATIENT"), signBody(true, stroke(), AUTHORIZE_PHOTOS), 200)).get("documentStatus").asString())
				.isEqualTo("FIRMADO");
	}

	@Test
	void rejectionByARequiredParticipantEndsTheDocumentAndAnOptionalOneDoesNot() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "SIG_REJ", FIELDS_BASIC, SIGNERS_WITH_OPTIONAL_WITNESS, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(35));

		JsonNode doc = issued(dentist, patient, template, participants(patientParticipant(), witnessParticipant()));
		String id = doc.get("id").asString();
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + participantId(doc, "WITNESS") + "/reject", "{\"reason\":\"No desea firmar\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.participantStatus").value("REJECTED"));
		assertThat(statusOf(id)).isEqualTo("PENDIENTE_FIRMA");
		assertThat(JSON.readTree(sign(dentist, id, participantId(doc, "PATIENT"), signBody(true, stroke(), AUTHORIZE_PHOTOS), 200)).get("documentStatus").asString())
				.isEqualTo("FIRMADO");

		JsonNode second = issued(dentist, patient, template, participants(patientParticipant()));
		String id2 = second.get("id").asString();
		dentist.client().post("/api/patient-documents/" + id2 + "/participants/" + participantId(second, "PATIENT") + "/reject", "{}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.documentStatus").value("RECHAZADO"));
		sign(dentist, id2, participantId(second, "PATIENT"), signBody(true, stroke(), AUTHORIZE_PHOTOS), 409);
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET status = 'FIRMADO' WHERE id = CAST(:d AS uuid)").param("d", id2).update())
				.hasMessageContaining("not allowed");
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_REJECTED' AND details->>'documentId' = :d").param("d", id2).query(Long.class).single())
				.isEqualTo(1L);
	}

	@Test
	void aMinorsDocumentIsSignedByTheRepresentativeWhoAlsoAnswersTheAuthorizations() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "SIG_MINOR", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		String rep = "{\"role\":\"LEGAL_REPRESENTATIVE\",\"representativeId\":\"" + representative(child) + "\"}";
		JsonNode doc = issued(dentist, child, template, participants(patientParticipant(), rep));
		String id = doc.get("id").asString();

		// The child's own slot is not required and carries no decision; the representative decides.
		sign(dentist, id, participantId(doc, "PATIENT"), signBody(true, stroke(), AUTHORIZE_PHOTOS), 422);
		JsonNode done = JSON.readTree(sign(dentist, id, participantId(doc, "LEGAL_REPRESENTATIVE"), signBody(true, stroke(),
				"[{\"key\":\"authorize_photos\",\"decision\":\"DENY\"}]"), 200));
		assertThat(done.get("documentStatus").asString()).isEqualTo("PARCIALMENTE_FIRMADO");   // the optional child slot is still pending
		assertThat(jdbc.sql("SELECT acting_as FROM signature_evidence WHERE participant_id = CAST(:p AS uuid)").param("p", participantId(doc, "LEGAL_REPRESENTATIVE"))
				.query(String.class).single()).isEqualTo("REPRESENTATIVE");
		dentist.client().post("/api/patient-documents/" + id + "/complete", "{}").andExpect(status().isOk());
	}

	@Test
	void onlyTheProfessionalMaySignWithoutDrawing() throws Exception {
		Actor dentist = actor("DENTIST");
		String adultTemplate = approvedTemplate(dentist, "SIG_NOSTROKE", FIELDS_BASIC, SIGNERS_WITH_OPTIONAL_WITNESS, "DIENTE");
		JsonNode doc = issued(dentist, patient(LocalDate.now().minusYears(35)), adultTemplate, participants(patientParticipant(), witnessParticipant()));
		String id = doc.get("id").asString();

		for (String empty : new String[] { null, "", blankStroke() }) {
			assertThat(sign(dentist, id, participantId(doc, "PATIENT"), signBody(true, empty, AUTHORIZE_PHOTOS), 422)).contains("Dibuje la firma");
			assertThat(sign(dentist, id, participantId(doc, "WITNESS"), signBody(true, empty, "[]"), 422)).contains("Dibuje la firma");
		}

		String minorTemplate = approvedTemplate(dentist, "SIG_NOSTROKE_MIN", FIELDS_BASIC, SIGNERS_PATIENT_DENTIST, "DIENTE");
		UUID child = patient(LocalDate.now().minusYears(8));
		String rep = "{\"role\":\"LEGAL_REPRESENTATIVE\",\"representativeId\":\"" + representative(child) + "\"}";
		JsonNode minor = issued(dentist, child, minorTemplate, participants(patientParticipant(), rep, dentistParticipant(dentist.id())));
		String minorId = minor.get("id").asString();
		assertThat(sign(dentist, minorId, participantId(minor, "LEGAL_REPRESENTATIVE"), signBody(true, null, AUTHORIZE_PHOTOS), 422))
				.contains("Dibuje la firma");
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id IN (CAST(:a AS uuid), CAST(:b AS uuid))")
				.param("a", id).param("b", minorId).query(Long.class).single()).isZero();

		// The professional signs with their own session: the stroke stays optional.
		sign(dentist, minorId, participantId(minor, "DENTIST"), signBody(false, null, "[]"), 200);
	}

	@Test
	void signingRequiresTheSignPermissionAndAnOpenDocument() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "SIG_PERM", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(35));
		JsonNode doc = issued(dentist, patient, template, participants(patientParticipant()));
		String id = doc.get("id").asString();
		String p = participantId(doc, "PATIENT");

		for (String role : new String[] { "ASSISTANT", "ADMIN" }) {
			Actor other = actor(role);
			sign(other, id, p, signBody(true, stroke(), AUTHORIZE_PHOTOS), 403);
			other.client().post("/api/patient-documents/" + id + "/participants/" + p + "/signing-link", "{}").andExpect(status().isForbidden());
			other.client().post("/api/patient-documents/" + id + "/participants/" + p + "/reject", "{}").andExpect(status().isForbidden());
			other.client().post("/api/patient-documents/" + id + "/session-controls", "{}").andExpect(status().isForbidden());
		}
		// A participant of another document is not found, and a draft is not open for signature.
		JsonNode draft = createDocument(dentist, patient, template, participants(patientParticipant()), 201);
		sign(dentist, draft.get("id").asString(), p, signBody(true, stroke(), AUTHORIZE_PHOTOS), 409);
		sign(dentist, id, UUID.randomUUID().toString(), signBody(true, stroke(), AUTHORIZE_PHOTOS), 404);
		dentist.client().post("/api/patient-documents/" + id + "/expire", "{}").andExpect(status().isOk());
		sign(dentist, id, p, signBody(true, stroke(), AUTHORIZE_PHOTOS), 409);
	}

	@Test
	void twoPeopleSigningTheSameParticipantAtOnceProduceExactlyOneSignature() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "SIG_RACE", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(35));
		JsonNode doc = issued(dentist, patient, template, participants(patientParticipant()));
		UUID id = UUID.fromString(doc.get("id").asString());
		UUID p = UUID.fromString(participantId(doc, "PATIENT"));
		SonrisaUserDetails who = new SonrisaUserDetails(dentist.id(), dentist.email(), "Dentista", "", true, false, java.util.Set.of("DENTIST"),
				java.util.Set.of("document:sign", "document:issue", "document:read"));
		SigningService.SignRequest request = new SigningService.SignRequest(true, true, List.of("READ_COMPLETE", "EXPRESS_ACCEPTANCE"), stroke(),
				List.of(new SigningService.DecisionInput("authorize_photos", "AUTHORIZE")));

		int outcomes = race(4, () -> signingService.signInPerson(who, id, p, request, new SigningService.ClientContext("127.0.0.1", "test")));
		assertThat(outcomes).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = :d").param("d", id).query(Long.class).single()).isEqualTo(1L);
		assertThat(jdbc.sql("SELECT count(*) FROM authorization_decision WHERE document_id = :d").param("d", id).query(Long.class).single()).isEqualTo(1L);
		assertThat(statusOf(id.toString())).isEqualTo("FIRMADO");
		assertThat(jdbc.sql("SELECT count(*) FROM patient_document WHERE id = :d AND final_pdf_file_id IS NOT NULL").param("d", id).query(Long.class).single()).isEqualTo(1L);
	}

	/** Runs the same operation from several threads at once; returns how many succeeded. Every failure must be a clean 4xx. */
	int race(int threads, Callable<?> operation) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		CountDownLatch ready = new CountDownLatch(threads);
		CountDownLatch go = new CountDownLatch(1);
		try {
			List<Future<Boolean>> results = new java.util.ArrayList<>();
			for (int i = 0; i < threads; i++) {
				results.add(pool.submit(() -> {
					ready.countDown();
					go.await();
					try {
						operation.call();
						return true;
					}
					catch (ApiException ex) {
						assertThat(ex.status().is4xxClientError()).isTrue();
						return false;
					}
				}));
			}
			ready.await();
			go.countDown();
			int ok = 0;
			for (Future<Boolean> f : results) {
				ok += f.get() ? 1 : 0;
			}
			return ok;
		}
		finally {
			pool.shutdownNow();
		}
	}
}
