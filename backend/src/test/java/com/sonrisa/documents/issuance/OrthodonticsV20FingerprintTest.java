package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import com.sonrisa.documents.issuance.DocumentRepository.DocRow;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Backwards compatibility of the V22 approval fingerprint after the additive V20 part (RC-1..RC-8). The reference algorithm
 * is a literal copy of {@code DocumentApprovalService.fingerprint} as it was at commit 90f5a78 (before V20): a document with no
 * clinical snapshot must produce, byte for byte, what that code produced. Synthetic data only.
 */
@Import(OrthodonticsV20Support.OrthoMaps.class)
class OrthodonticsV20FingerprintTest extends OrthodonticsV20Support {

	/** The fingerprint parts exactly as of 90f5a78, in order. */
	private static final List<String> HEAD_PARTS = List.of("pdf", "fieldmap", "basePdf", "template", "values", "patientAndProcedure", "participants",
			"legalRepresentatives", "professional");

	@Autowired
	private DocumentRepository repository;
	@Autowired
	private JsonMapper jsonMapper;

	private record Reference(String sha256, Map<String, String> parts) {
	}

	private static String sha256(byte[] bytes) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	/** Literal copy of the pre-V20 algorithm (90f5a78). Do not "improve" it: it is the reference. */
	private Reference referenceFingerprint(UUID documentId) throws Exception {
		DocRow doc = repository.find(documentId).orElseThrow();
		Map<String, String> parts = new LinkedHashMap<>();
		parts.put("pdf", doc.unsignedSha() == null ? "" : doc.unsignedSha());
		var frozen = repository.frozenAssets(doc.id());
		parts.put("fieldmap", String.valueOf(frozen.fieldmapSha256()));
		parts.put("basePdf", String.valueOf(frozen.basePdfSha256()));
		var hashes = repository.versionHashes(doc.templateVersionId());
		parts.put("template", doc.templateVersionId() + ":" + hashes.map(h -> h.originalSha256() + "/" + h.contentSha256()).orElse("?"));
		parts.put("values", sha256(doc.fieldValuesJson().getBytes(StandardCharsets.UTF_8)));
		parts.put("patientAndProcedure", sha256((doc.patientId() + "|" + doc.recordId() + "|" + doc.treatmentItemId() + "|" + doc.encounterId())
				.getBytes(StandardCharsets.UTF_8)));
		StringBuilder people = new StringBuilder();
		StringBuilder reps = new StringBuilder();
		for (ParticipantRow p : repository.participants(doc.id())) {
			people.append(p.role()).append('|').append(p.fullName()).append('|').append(p.documentType()).append('|').append(p.documentNumber())
					.append('|').append(p.representativeId()).append('|').append(p.userId()).append('|').append(p.required()).append('|')
					.append(p.position()).append(';');
			if (p.representativeId() != null) {
				repository.representative(p.representativeId()).ifPresent(r -> reps.append(r.id()).append('|').append(r.fullName()).append('|')
						.append(r.documentType()).append('|').append(r.documentNumber()).append('|').append(r.relationship()).append(';'));
			}
		}
		parts.put("participants", sha256(people.toString().getBytes(StandardCharsets.UTF_8)));
		parts.put("legalRepresentatives", sha256(reps.toString().getBytes(StandardCharsets.UTF_8)));
		parts.put("professional", jdbc.sql("SELECT snapshot_sha256 FROM document_professional_snapshot WHERE document_id = :d")
				.param("d", doc.id()).query(String.class).optional().orElse("none"));
		return new Reference(sha256(jsonMapper.writeValueAsString(parts).getBytes(StandardCharsets.UTF_8)), parts);
	}

	private JsonNode approvedEvent(String documentId) throws Exception {
		return jsonMapper.readTree(jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'DOCUMENT_APPROVED' AND details->>'documentId' = :d ORDER BY id DESC LIMIT 1")
				.param("d", documentId).query(String.class).single());
	}

	private String plainIssued(Actor dentist) throws Exception {
		UUID patient = patient(LocalDate.now().minusYears(35));
		record(patient, dentist.id());
		String id = createDocument(dentist, patient, plainTemplate(dentist), participantsOf(dentist), 201).get("id").asString();
		issueBody(dentist, id, 200);
		return id;
	}

	private String orthoIssued(Actor dentist) throws Exception {
		UUID patient = patient(LocalDate.now().minusYears(35));
		record(patient, dentist.id());
		fillAll(dentist, patient, true);
		String id = createDocument(dentist, patient, orthoTemplate(dentist), participantsOf(dentist), 201).get("id").asString();
		issueBody(dentist, id, 200);
		return id;
	}

	@Test
	void rc1_rc2_rc8_aDocumentWithoutSnapshotKeepsTheExactPartsAndTheHashOfTheReferenceAlgorithm() throws Exception {
		Actor dentist = actor("DENTIST");
		String id = plainIssued(dentist);
		approve(dentist, id);
		JsonNode event = approvedEvent(id);
		Reference reference = referenceFingerprint(UUID.fromString(id));
		// RC-1: no clinicalValues part, same keys in the same order; RC-8: the traced parts are the historical ones
		assertThat(reference.parts().keySet()).containsExactlyElementsOf(HEAD_PARTS);
		List<String> traced = event.get("fingerprintParts").propertyNames().stream().toList();
		// jsonb does not keep key order: the order is proven by the hash below, computed over the ordered parts
		assertThat(traced).as("RC-1/RC-8: exactly the historical parts, no clinicalValues").containsExactlyInAnyOrderElementsOf(HEAD_PARTS);
		for (String part : HEAD_PARTS) {
			assertThat(event.get("fingerprintParts").get(part).asString()).as("part " + part).isEqualTo(reference.parts().get(part));
		}
		// RC-2: the fingerprint recorded by the new code is the one the pre-V20 code computes
		assertThat(event.get("fingerprint").asString()).isEqualTo(reference.sha256());
		assertThat(approval(dentist, id).get("state").asString()).isEqualTo("APPROVED");
	}

	@Test
	void rc3_rc4_rc5_anApprovalRecordedByThePreV20AlgorithmStaysApprovedAndTheDocumentCanBeSigned() throws Exception {
		Actor dentist = actor("DENTIST");
		String id = plainIssued(dentist);
		assertThat(approval(dentist, id).get("state").asString()).isEqualTo("PENDING_REVIEW");
		// the approval is written exactly as the code before V20 would have: its fingerprint comes from the reference algorithm
		Reference reference = referenceFingerprint(UUID.fromString(id));
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("documentId", id);
		details.put("result", "APPROVED");
		details.put("fingerprint", reference.sha256());
		details.put("fingerprintParts", reference.parts());
		details.put("checklist", Map.of("PDF_REVIEWED", true));
		jdbc.sql("""
				INSERT INTO audit_event (event_type, outcome, actor_user_id, actor_email, details)
				VALUES ('DOCUMENT_APPROVED', 'SUCCESS', :u, :e, CAST(:d AS jsonb))""").param("u", dentist.id()).param("e", dentist.email())
				.param("d", jsonMapper.writeValueAsString(details)).update();
		JsonNode view = approval(dentist, id);
		assertThat(view.get("state").asString()).as("RC-3: it does not become INVALIDATED").isEqualTo("APPROVED");
		assertThat(view.get("integrityOk").asBoolean()).as("RC-5: integrity check of the earlier document").isTrue();
		// RC-4: signing works as before
		JsonNode doc = JSON.readTree(dentist.client().get("/api/patient-documents/" + id).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + participantId(doc, "PATIENT") + "/sign",
				signBody(true, stroke(), "[]")).andExpect(status().isOk());
		assertThat(statusOf(id)).isIn("PARCIALMENTE_FIRMADO", "FIRMADO");
	}

	@Test
	void rc6_rc7_aDocumentWithSnapshotHasTheClinicalValuesPartAndItsApprovalHolds() throws Exception {
		Actor dentist = actor("DENTIST");
		String id = orthoIssued(dentist);
		approve(dentist, id);
		JsonNode event = approvedEvent(id);
		List<String> traced = event.get("fingerprintParts").propertyNames().stream().toList();
		// every historical part is still there; the new one is added
		assertThat(traced).containsExactlyInAnyOrderElementsOf(java.util.stream.Stream.concat(HEAD_PARTS.stream(), java.util.stream.Stream.of("clinicalValues")).toList());
		List<String> hashes = jdbc.sql("SELECT field_key || ':' || snapshot_sha256 FROM document_clinical_snapshot WHERE document_id = CAST(:d AS uuid) ORDER BY field_key")
				.param("d", id).query(String.class).list();
		assertThat(hashes).hasSize(5);
		assertThat(event.get("fingerprintParts").get("clinicalValues").asString())
				.as("RC-6: sha256 of the snapshot hashes ordered by field key").isEqualTo(sha256(String.join("\n", hashes).getBytes(StandardCharsets.UTF_8)));
		// the other parts are still the reference ones, and the whole is stable
		Reference reference = referenceFingerprint(UUID.fromString(id));
		for (String part : HEAD_PARTS) {
			assertThat(event.get("fingerprintParts").get(part).asString()).isEqualTo(reference.parts().get(part));
		}
		assertThat(event.get("fingerprint").asString()).as("the fingerprint now includes the snapshot").isNotEqualTo(reference.sha256());
		assertThat(approval(dentist, id).get("state").asString()).as("RC-7").isEqualTo("APPROVED");
		assertThat(approval(dentist, id).get("state").asString()).isEqualTo("APPROVED");
	}

	@Test
	void alteringTheFrozenValuesInvalidatesTheApproval() throws Exception {
		Actor dentist = actor("DENTIST");
		String id = orthoIssued(dentist);
		approve(dentist, id);
		assertThat(approval(dentist, id).get("state").asString()).isEqualTo("APPROVED");
		// only the owner of the schema can get around the append-only triggers; that is what a tampering would need
		jdbc.sql("ALTER TABLE document_clinical_snapshot DISABLE TRIGGER document_clinical_snapshot_guard_trg").update();
		try {
			jdbc.sql("UPDATE document_clinical_snapshot SET printed_justification = 'Alterado' WHERE document_id = CAST(:d AS uuid) AND field_key = 'skeletal_class'")
					.param("d", id).update();
		}
		finally {
			jdbc.sql("ALTER TABLE document_clinical_snapshot ENABLE TRIGGER document_clinical_snapshot_guard_trg").update();
		}
		JsonNode view = approval(dentist, id);
		assertThat(view.get("state").asString()).isEqualTo("INVALIDATED");
		assertThat(view.get("changed").toString()).contains("clinicalValues");
	}

	@Test
	void anApprovedDocumentOfAnotherFormatIsNotAffectedByAnOrthodonticOne() throws Exception {
		Actor dentist = actor("DENTIST");
		String plain = plainIssued(dentist);
		approve(dentist, plain);
		String ortho = orthoIssued(dentist);
		approve(dentist, ortho);
		assertThat(approval(dentist, plain).get("state").asString()).isEqualTo("APPROVED");
		assertThat(approvedEvent(plain).get("fingerprintParts").has("clinicalValues")).isFalse();
		assertThat(approvedEvent(ortho).get("fingerprintParts").has("clinicalValues")).isTrue();
	}
}
