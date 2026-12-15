package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.overlay.SignatureAreaTest;
import com.sonrisa.documents.templates.TemplateApiIntegrationTest;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/**
 * Storage, integrity and traceability of the fidelity flow: every file that must be kept is in the one private storage,
 * related to its record and hash-verified; any change is detected; a new template version never touches issued documents.
 */
class DocumentStorageIntegrityIntegrationTest extends DocumentTestSupport {

	@Autowired
	private SonrisaProperties properties;

	@AfterEach
	void resetMap() {
		SyntheticFidelityConfig.alteredMap = false;
	}

	private record Case(Actor dentist, String templateId, String versionId, String id, String patientP, String dentistP, byte[] docx) {
	}

	private static String sha(byte[] b) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
	}

	private static String redStroke() throws Exception {
		return Base64.getEncoder().encodeToString(SignatureAreaTest.stroke(Color.RED));
	}

	private Path pathOf(UUID fileId) {
		UUID key = jdbc.sql("SELECT storage_key FROM stored_file WHERE id = :i").param("i", fileId).query(UUID.class).single();
		return Path.of(properties.storage().root()).toAbsolutePath().normalize().resolve(key.toString().substring(0, 2)).resolve(key.toString());
	}

	/** Uploads and approves a synthetic format, then creates and issues a document (nothing signed yet). */
	private Case issuedCase(String code) throws Exception {
		Actor dentist = actor("DENTIST");
		byte[] docx = TemplateApiIntegrationTest.syntheticDocx("", "DIENTE");
		JsonNode created = upload(dentist, SyntheticFidelityConfig.PREFIX + code, docx);
		String templateId = created.get("templateId").asString();
		String versionId = created.get("version").get("id").asString();
		approve(dentist, templateId, versionId);
		String id = createDocument(dentist, patient(LocalDate.now().minusYears(35)), templateId,
				participants(patientParticipant(), dentistParticipant(dentist.id())), 201).get("id").asString();
		JsonNode issued = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		approve(dentist, id);
		return new Case(dentist, templateId, versionId, id, participantId(issued, "PATIENT"), participantId(issued, "DENTIST"), docx);
	}

	private void approve(Actor dentist, String templateId, String versionId) throws Exception {
		String base = "/api/document-templates/" + templateId + "/versions/" + versionId;
		dentist.client().put(base + "/fields", FidelityPdfIntegrationTest.FIELDS).andExpect(status().isOk());
		dentist.client().put(base + "/signers", FidelityPdfIntegrationTest.SIGNERS).andExpect(status().isOk());
		dentist.client().post(base + "/submit", null).andExpect(status().isOk());
		dentist.client().post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());
	}

	private void signAll(Case c) throws Exception {
		c.dentist().client().post("/api/patient-documents/" + c.id() + "/participants/" + c.patientP() + "/sign", signBody(true, redStroke(), "[]"))
				.andExpect(status().isOk());
		c.dentist().client().post("/api/patient-documents/" + c.id() + "/participants/" + c.dentistP() + "/sign", signBody(false, null, "[]"))
				.andExpect(status().isOk());
	}

	private JsonNode view(Case c) throws Exception {
		return JSON.readTree(c.dentist().client().get("/api/patient-documents/" + c.id()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	private JsonNode verify(Case c) throws Exception {
		return JSON.readTree(c.dentist().client().post("/api/patient-documents/" + c.id() + "/verify", "{}").andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	private byte[] download(Actor who, String id, String file, int expected) throws Exception {
		String url = "/api/patient-documents/" + id + "/pdf" + (file == null ? "" : "?file=" + file);
		if (expected != 200) {
			return who.client().get(url).andExpect(status().is(expected)).andReturn().getResponse().getContentAsByteArray();
		}
		MvcResult started = who.client().get(url).andExpect(request().asyncStarted()).andReturn();
		return mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
	}

	@Test
	void everyFileThatMustBeKeptIsInTheOneStorageRelatedToItsRecordAndHashVerified() throws Exception {
		Case c = issuedCase("STORE");
		signAll(c);
		JsonNode doc = view(c);

		// Original DOCX of the exact version, issued PDF, final PDF and the signature image: registry hash = file on disk.
		List<UUID> files = jdbc.sql("""
				SELECT v.original_file_id FROM document_template_version v WHERE v.id = CAST(:v AS uuid)
				UNION ALL SELECT unsigned_pdf_file_id FROM patient_document WHERE id = CAST(:d AS uuid)
				UNION ALL SELECT final_pdf_file_id FROM patient_document WHERE id = CAST(:d AS uuid)
				UNION ALL SELECT stroke_file_id FROM signature_evidence WHERE document_id = CAST(:d AS uuid) AND stroke_file_id IS NOT NULL
				""").param("v", c.versionId()).param("d", c.id()).query(UUID.class).list();
		assertThat(files).hasSize(4).doesNotHaveDuplicates();
		for (UUID f : files) {
			String registry = jdbc.sql("SELECT sha256 FROM stored_file WHERE id = :i").param("i", f).query(String.class).single();
			assertThat(sha(Files.readAllBytes(pathOf(f)))).as("file %s", f).isEqualTo(registry);
		}
		// The original is the very DOCX that was uploaded, and its hash is the one recorded on the version.
		assertThat(sha(Files.readAllBytes(pathOf(files.get(0))))).isEqualTo(sha(c.docx()));
		assertThat(jdbc.sql("SELECT original_sha256 FROM document_template_version WHERE id = CAST(:v AS uuid)").param("v", c.versionId()).query(String.class).single())
				.isEqualTo(sha(c.docx()));
		// No second storage and no duplicated bytes: the document added exactly issued + final + one signature image.
		assertThat(jdbc.sql("SELECT count(*) FROM stored_file WHERE sha256 = :h").param("h", doc.get("finalPdfSha256").asString()).query(Long.class).single()).isEqualTo(1L);

		// The PDFs say which original and map they were made from, and the final one keeps it.
		var issuedProv = FidelityPdfService.provenance(download(c.dentist(), c.id(), "issued", 200));
		var finalProv = FidelityPdfService.provenance(download(c.dentist(), c.id(), null, 200));
		assertThat(issuedProv.get(FidelityPdfService.ORIGINAL_KEY)).isEqualTo(sha(c.docx()));
		assertThat(issuedProv.get(FidelityPdfService.BASE_KEY)).hasSize(64);
		assertThat(finalProv).isEqualTo(issuedProv);

		JsonNode check = verify(c);
		assertThat(check.get("valid").asBoolean()).isTrue();
		assertThat(check.get("originalDocx").get("valid").asBoolean()).isTrue();
		assertThat(check.get("signatureImagesChecked").asInt()).isEqualTo(1);
	}

	@Test
	void theTemplateOriginalOfTheDocumentDownloadsIntactAndOnlyWithPermission() throws Exception {
		Case c = issuedCase("ORIG");
		byte[] downloaded = download(c.dentist(), c.id(), "original", 200);
		assertThat(sha(downloaded)).isEqualTo(sha(c.docx()));
		assertThat(jdbc.sql("SELECT count(*) FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type = 'DOWNLOADED' AND detail->>'file' = 'original'")
				.param("d", c.id()).query(Long.class).single()).isEqualTo(1L);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_DOWNLOADED' AND details->>'documentId' = :d AND details->>'file' = 'original'")
				.param("d", c.id()).query(Long.class).single()).isEqualTo(1L);

		Actor assistant = actor("ASSISTANT");
		download(assistant, c.id(), "original", 403);
		download(assistant, c.id(), null, 403);
		mvc.perform(MockMvcRequestBuilders.get("/api/patient-documents/" + c.id() + "/pdf?file=original")).andExpect(status().isUnauthorized());
		assertThat(jdbc.sql("SELECT count(*) FROM document_event WHERE document_id = CAST(:d AS uuid) AND event_type = 'DOWNLOADED'").param("d", c.id()).query(Long.class).single()).isEqualTo(1L);
	}

	@Test
	void anyAlteredFileIsDetectedNamedAndNeverDeliveredAndRestoringItRecovers() throws Exception {
		Case c = issuedCase("ALT");
		signAll(c);
		UUID original = jdbc.sql("SELECT original_file_id FROM document_template_version WHERE id = CAST(:v AS uuid)").param("v", c.versionId()).query(UUID.class).single();
		UUID strokeFile = jdbc.sql("SELECT stroke_file_id FROM signature_evidence WHERE document_id = CAST(:d AS uuid) AND stroke_file_id IS NOT NULL")
				.param("d", c.id()).query(UUID.class).single();
		UUID issuedFile = jdbc.sql("SELECT unsigned_pdf_file_id FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", c.id()).query(UUID.class).single();

		record Target(UUID file, String problem, String download) {
		}
		for (Target t : List.of(new Target(original, "TEMPLATE_ORIGINAL_DOCX_BYTES_ALTERED_OR_MISSING", "original"),
				new Target(strokeFile, "SIGNATURE_IMAGE_BYTES_ALTERED_OR_MISSING", null),
				new Target(issuedFile, "ISSUED_PDF_BYTES_ALTERED_OR_MISSING", "issued"))) {
			Path path = pathOf(t.file());
			byte[] good = Files.readAllBytes(path);
			byte[] bad = good.clone();
			bad[bad.length / 2] ^= 0x01;
			Files.write(path, bad, StandardOpenOption.TRUNCATE_EXISTING);
			JsonNode broken = verify(c);
			assertThat(broken.get("valid").asBoolean()).as(t.problem()).isFalse();
			assertThat(broken.get("problems").toString()).contains(t.problem());
			if (t.download() != null) {
				assertThat(new String(download(c.dentist(), c.id(), t.download(), 500), StandardCharsets.ISO_8859_1)).doesNotContain("%PDF").doesNotContain("PK");
			}
			Files.delete(path); // a missing file is reported the same way
			assertThat(verify(c).get("problems").toString()).contains(t.problem());
			Files.write(path, good); // restored from backup
			assertThat(verify(c).get("valid").asBoolean()).as("after restoring %s", t.problem()).isTrue();
		}
	}

	@Test
	void aNewTemplateVersionNeverChangesDocumentsAlreadyIssuedOrSigned() throws Exception {
		Case c = issuedCase("HIST");
		signAll(c);
		JsonNode before = view(c);
		byte[] finalBefore = download(c.dentist(), c.id(), null, 200);
		byte[] issuedBefore = download(c.dentist(), c.id(), "issued", 200);

		// A second, different version is uploaded and approved: it becomes the current one.
		byte[] docx2 = TemplateApiIntegrationTest.syntheticDocx("", "ALAMBRE");
		MockMultipartFile file = new MockMultipartFile("file", "plantilla.docx", "application/octet-stream", docx2);
		JsonNode v2 = JSON.readTree(c.dentist().client().send(MockMvcRequestBuilders.multipart("/api/document-templates/" + c.templateId() + "/versions").file(file))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		String v2Id = v2.get("version").get("id").asString();
		approve(c.dentist(), c.templateId(), v2Id);
		assertThat(jdbc.sql("SELECT status FROM document_template_version WHERE id = CAST(:v AS uuid)").param("v", c.versionId()).query(String.class).single()).isNotEqualTo("CURRENT");
		c.dentist().client().post("/api/document-templates/" + c.templateId() + "/deactivate", "{}").andExpect(status().isOk());

		// The signed document keeps its version, its files, its bytes and its hashes; verification still passes.
		JsonNode after = view(c);
		assertThat(after.get("finalPdfSha256").asString()).isEqualTo(before.get("finalPdfSha256").asString());
		assertThat(after.get("unsignedPdfSha256").asString()).isEqualTo(before.get("unsignedPdfSha256").asString());
		assertThat(jdbc.sql("SELECT template_version_id::text FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", c.id()).query(String.class).single()).isEqualTo(c.versionId());
		assertThat(sha(download(c.dentist(), c.id(), null, 200))).isEqualTo(sha(finalBefore));
		assertThat(sha(download(c.dentist(), c.id(), "issued", 200))).isEqualTo(sha(issuedBefore));
		// The original it downloads is still the one of the version it was issued from, not the new one.
		assertThat(sha(download(c.dentist(), c.id(), "original", 200))).isEqualTo(sha(c.docx())).isNotEqualTo(sha(docx2));
		assertThat(verify(c).get("valid").asBoolean()).isTrue();
	}

	@Test
	void signingIsRefusedWhenTheReviewedMapChangedSinceIssuing() throws Exception {
		Case c = issuedCase("MAPCHG");
		SyntheticFidelityConfig.alteredMap = true;
		c.dentist().client().post("/api/patient-documents/" + c.id() + "/participants/" + c.patientP() + "/sign", signBody(true, redStroke(), "[]"))
				.andExpect(status().isConflict());
		assertThat(jdbc.sql("SELECT count(*) FROM signature_evidence WHERE document_id = CAST(:d AS uuid)").param("d", c.id()).query(Long.class).single()).isZero();
		SyntheticFidelityConfig.alteredMap = false;
		signAll(c);
		assertThat(view(c).get("status").asString()).isEqualTo("FIRMADO");
	}
}
