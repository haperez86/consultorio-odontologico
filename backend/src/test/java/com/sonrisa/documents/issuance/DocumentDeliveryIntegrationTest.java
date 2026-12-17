package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.templates.TemplateApiIntegrationTest;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.config.SonrisaProperties;

import tools.jackson.databind.JsonNode;

/** Download and verification of the PDFs of a document. Synthetic data only. */
class DocumentDeliveryIntegrationTest extends DocumentTestSupport {

	@Autowired
	private SonrisaProperties properties;
	@Autowired
	private DocumentDeliveryService delivery;

	private record Signed(Actor dentist, String id, String templateId, String finalSha, String issuedSha) {
	}

	private Signed signed(String code) throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, code, FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		JsonNode doc = issued(dentist, patient(LocalDate.now().minusYears(35)), template, participants(patientParticipant()));
		String id = doc.get("id").asString();
		dentist.client().post("/api/patient-documents/" + id + "/participants/" + participantId(doc, "PATIENT") + "/sign",
				signBody(true, stroke(), AUTHORIZE_PHOTOS)).andExpect(status().isOk());
		JsonNode view = JSON.readTree(dentist.client().get("/api/patient-documents/" + id).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		return new Signed(dentist, id, template, view.get("finalPdfSha256").asString(), view.get("unsignedPdfSha256").asString());
	}

	private byte[] download(Actor who, String id, String file, int expected) throws Exception {
		String url = "/api/patient-documents/" + id + "/pdf" + (file == null ? "" : "?file=" + file);
		if (expected != 200) {
			return who.client().get(url).andExpect(status().is(expected)).andReturn().getResponse().getContentAsByteArray();
		}
		MvcResult started = who.client().get(url).andExpect(request().asyncStarted()).andReturn();
		return mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk())
				.andExpect(header().string("Content-Type", "application/pdf"))
				.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
				.andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
				.andReturn().getResponse().getContentAsByteArray();
	}

	private static String sha(byte[] bytes) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	private Path pathOfFinal(String id) {
		UUID key = jdbc.sql("SELECT f.storage_key FROM patient_document d JOIN stored_file f ON f.id = d.final_pdf_file_id WHERE d.id = CAST(:id AS uuid)")
				.param("id", id).query(UUID.class).single();
		return Path.of(properties.storage().root()).toAbsolutePath().normalize().resolve(key.toString().substring(0, 2)).resolve(key.toString());
	}

	private long count(String sql, String id) {
		return jdbc.sql(sql).param("id", id).query(Long.class).single();
	}

	@Test
	void theSignedPdfDownloadsWithItsVerifiedHashAndLeavesATrail() throws Exception {
		Signed s = signed("DEL_OK");
		byte[] pdf = download(s.dentist(), s.id(), null, 200);
		assertThat(new String(pdf, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
		assertThat(sha(pdf)).isEqualTo(s.finalSha());
		byte[] issued = download(s.dentist(), s.id(), "issued", 200);
		assertThat(sha(issued)).isEqualTo(s.issuedSha()).isNotEqualTo(s.finalSha());

		assertThat(count("SELECT count(*) FROM document_event WHERE document_id = CAST(:id AS uuid) AND event_type = 'DOWNLOADED'", s.id())).isEqualTo(2L);
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_DOWNLOADED' AND outcome = 'SUCCESS' AND details->>'documentId' = :id", s.id()))
				.isEqualTo(2L);
		// The file-level trail records the same downloads, with the stored file's hash and never its path.
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FILE_DOWNLOADED' AND details->>'sha256' = :id", s.finalSha())).isGreaterThanOrEqualTo(1L);
	}

	@Test
	void viewingInlineIsNotRecordedAsADownloadButIsAudited() throws Exception {
		Signed s = signed("DEL_VIEW");
		String url = "/api/patient-documents/" + s.id() + "/pdf?file=final&disposition=inline";
		MvcResult started = s.dentist().client().get(url).andExpect(request().asyncStarted()).andReturn();
		byte[] pdf = mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk())
				.andExpect(header().string("Content-Type", "application/pdf"))
				.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("inline")))
				.andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
				.andReturn().getResponse().getContentAsByteArray();
		assertThat(sha(pdf)).isEqualTo(s.finalSha());

		assertThat(count("SELECT count(*) FROM document_event WHERE document_id = CAST(:id AS uuid) AND event_type = 'DOWNLOADED'", s.id())).isZero();
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_DOWNLOADED' AND details->>'documentId' = :id", s.id())).isZero();
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_VIEWED' AND outcome = 'SUCCESS' AND details->>'documentId' = :id", s.id()))
				.isEqualTo(1L);

		// An explicit download (and the default) still counts as a download.
		download(s.dentist(), s.id(), "final", 200);
		assertThat(count("SELECT count(*) FROM document_event WHERE document_id = CAST(:id AS uuid) AND event_type = 'DOWNLOADED'", s.id())).isEqualTo(1L);
		// Anything but inline/attachment is refused instead of silently guessed.
		s.dentist().client().get("/api/patient-documents/" + s.id() + "/pdf?disposition=weird").andExpect(status().isBadRequest());
	}

	@Test
	void accessIsDeniedWithoutPermissionAndNothingIsPublic() throws Exception {
		Signed s = signed("DEL_AUTH");
		for (String role : new String[] { "ASSISTANT", "ADMIN" }) {
			Actor other = actor(role);
			download(other, s.id(), null, 403);
			download(other, s.id(), "issued", 403);
			other.client().post("/api/patient-documents/" + s.id() + "/verify", "{}").andExpect(status().isForbidden());
		}
		mvc.perform(MockMvcRequestBuilders.get("/api/patient-documents/" + s.id() + "/pdf")).andExpect(status().isUnauthorized());
		mvc.perform(MockMvcRequestBuilders.post("/api/patient-documents/" + s.id() + "/verify")).andExpect(status().is4xxClientError());
		// Remote signers have no way to read the signed PDF through the public API.
		mvc.perform(MockMvcRequestBuilders.get("/api/public/signing/document")).andExpect(status().is4xxClientError());
		assertThat(count("SELECT count(*) FROM document_event WHERE document_id = CAST(:id AS uuid) AND event_type IN ('DOWNLOADED','VERIFIED')", s.id())).isZero();

		// A document that is not signed yet has no final PDF, and an unknown one does not exist.
		JsonNode draft = createDocument(s.dentist(), patient(LocalDate.now().minusYears(40)), s.templateId(), participants(patientParticipant()), 201);
		download(s.dentist(), draft.get("id").asString(), null, 409);
		download(s.dentist(), draft.get("id").asString(), "issued", 409);
		download(s.dentist(), UUID.randomUUID().toString(), null, 404);
	}

	@Test
	void verificationChecksTheWholeChainAndIsRecorded() throws Exception {
		Signed s = signed("DEL_VER");
		JsonNode v = JSON.readTree(s.dentist().client().post("/api/patient-documents/" + s.id() + "/verify", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(v.get("valid").asBoolean()).isTrue();
		assertThat(v.get("problems").size()).isZero();
		assertThat(v.get("issuedPdf").get("valid").asBoolean()).isTrue();
		assertThat(v.get("finalPdf").get("documentSha256").asString()).isEqualTo(s.finalSha());
		assertThat(v.get("finalPdf").get("registrySha256").asString()).isEqualTo(s.finalSha());
		assertThat(v.get("templateOriginalSha256").asString()).hasSize(64);
		assertThat(v.get("templateContentSha256").asString()).hasSize(64);
		assertThat(v.get("evidence").size()).isEqualTo(1);
		assertThat(v.get("evidence").get(0).get("pointsAtIssuedPdf").asBoolean()).isTrue();
		assertThat(v.get("evidence").get(0).get("documentSha256").asString()).isEqualTo(s.issuedSha());

		assertThat(count("SELECT count(*) FROM document_event WHERE document_id = CAST(:id AS uuid) AND event_type = 'VERIFIED'", s.id())).isEqualTo(1L);
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_VERIFIED' AND outcome = 'SUCCESS' AND details->>'documentId' = :id", s.id())).isEqualTo(1L);
		s.dentist().client().post("/api/patient-documents/" + s.id() + "/verify", "{}").andExpect(status().isOk());
		assertThat(count("SELECT count(*) FROM document_event WHERE document_id = CAST(:id AS uuid) AND event_type = 'VERIFIED'", s.id())).isEqualTo(2L);
		s.dentist().client().post("/api/patient-documents/" + UUID.randomUUID() + "/verify", "{}").andExpect(status().isNotFound());
	}

	@Test
	void anAlteredOrMissingPdfIsReportedNeverDeliveredAndRecovers() throws Exception {
		Signed s = signed("DEL_ALT");
		Path file = pathOfFinal(s.id());
		byte[] original = Files.readAllBytes(file);

		byte[] tampered = original.clone();
		tampered[tampered.length / 2] ^= 0x01;
		Files.write(file, tampered, StandardOpenOption.TRUNCATE_EXISTING);
		// Not a single byte is delivered; the failure is audited as such.
		byte[] body = download(s.dentist(), s.id(), null, 500);
		assertThat(new String(body, StandardCharsets.UTF_8)).doesNotContain("%PDF");
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FILE_DOWNLOADED' AND outcome = 'FAILURE' AND details->>'sha256' = :id", s.finalSha())).isGreaterThanOrEqualTo(1L);
		assertThat(count("SELECT count(*) FROM document_event WHERE document_id = CAST(:id AS uuid) AND event_type = 'DOWNLOADED'", s.id())).isZero();
		JsonNode bad = JSON.readTree(s.dentist().client().post("/api/patient-documents/" + s.id() + "/verify", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(bad.get("valid").asBoolean()).isFalse();
		assertThat(bad.get("finalPdf").get("actualStatus").asString()).isEqualTo("BYTES_ALTERED_OR_MISSING");
		assertThat(bad.get("problems").toString()).contains("FINAL_PDF_BYTES_ALTERED_OR_MISSING");
		assertThat(bad.get("issuedPdf").get("valid").asBoolean()).isTrue();   // only the damaged file is blamed
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'DOCUMENT_VERIFIED' AND outcome = 'FAILURE' AND details->>'documentId' = :id", s.id())).isEqualTo(1L);
		assertThat(count("SELECT count(*) FROM document_event WHERE document_id = CAST(:id AS uuid) AND event_type = 'VERIFIED' AND detail->>'valid' = 'false'", s.id())).isEqualTo(1L);

		// Truncated and removed files behave the same.
		Files.write(file, new byte[] { '%', 'P', 'D', 'F' }, StandardOpenOption.TRUNCATE_EXISTING);
		download(s.dentist(), s.id(), null, 500);
		Files.delete(file);
		download(s.dentist(), s.id(), null, 500);
		assertThat(JSON.readTree(s.dentist().client().post("/api/patient-documents/" + s.id() + "/verify", "{}").andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8)).get("valid").asBoolean()).isFalse();

		// Putting the right bytes back (a restore from backup) makes the document verifiable and downloadable again.
		Files.write(file, original);
		assertThat(sha(download(s.dentist(), s.id(), null, 200))).isEqualTo(s.finalSha());
		assertThat(JSON.readTree(s.dentist().client().post("/api/patient-documents/" + s.id() + "/verify", "{}").andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8)).get("valid").asBoolean()).isTrue();
	}

	@Test
	void aSignedDocumentIsNeverRegeneratedWhenTheTemplateChanges() throws Exception {
		Signed s = signed("DEL_HIST");
		byte[] before = download(s.dentist(), s.id(), null, 200);

		// A new version of the template becomes current; the old one is superseded.
		MockMultipartFile file = new MockMultipartFile("file", "plantilla.docx", "application/octet-stream",
				TemplateApiIntegrationTest.syntheticDocx(TemplateApiIntegrationTest.paragraph("Parrafo nuevo sintetico")));
		JsonNode created = JSON.readTree(s.dentist().client().send(MockMvcRequestBuilders.multipart("/api/document-templates/" + s.templateId() + "/versions").file(file))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		String base = "/api/document-templates/" + s.templateId() + "/versions/" + created.get("version").get("id").asString();
		s.dentist().client().put(base + "/fields", FIELDS_BASIC).andExpect(status().isOk());
		s.dentist().client().put(base + "/signers", SIGNERS_PATIENT_ONLY).andExpect(status().isOk());
		s.dentist().client().post(base + "/submit", null).andExpect(status().isOk());
		s.dentist().client().post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());
		assertThat(count("SELECT count(*) FROM document_template_version WHERE template_id = CAST(:id AS uuid) AND status = 'CURRENT'", s.templateId())).isEqualTo(1L);

		byte[] after = download(s.dentist(), s.id(), null, 200);
		assertThat(after).isEqualTo(before);
		JsonNode v = JSON.readTree(s.dentist().client().post("/api/patient-documents/" + s.id() + "/verify", "{}").andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(v.get("valid").asBoolean()).isTrue();
		assertThat(v.get("versionNo").asInt()).isEqualTo(1);
		// The final PDF and its hash cannot be replaced afterwards either.
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET final_pdf_file_id = unsigned_pdf_file_id WHERE id = CAST(:id AS uuid)").param("id", s.id()).update())
				.hasMessageContaining("cannot be replaced");
	}

	@Test
	void concurrentVerificationsAndDownloadsAreIndependent() throws Exception {
		Signed s = signed("DEL_RACE");
		UUID id = UUID.fromString(s.id());
		SonrisaUserDetails who = new SonrisaUserDetails(s.dentist().id(), s.dentist().email(), "Dentista", "", true, false, java.util.Set.of("DENTIST"),
				java.util.Set.of("document:read", "document:sign", "document:issue"));
		AtomicInteger valid = new AtomicInteger();
		var pool = java.util.concurrent.Executors.newFixedThreadPool(6);
		try {
			var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
			for (int i = 0; i < 6; i++) {
				futures.add(pool.submit(() -> {
					if (delivery.verify(who, id).valid()) {
						valid.incrementAndGet();
					}
					try (var d = delivery.open(who, id, "final").stream()) {
						java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
						d.writeTo(out);
						assertThat(sha(out.toByteArray())).isEqualTo(s.finalSha());
					}
					return null;
				}));
			}
			for (var f : futures) {
				f.get();
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(valid.get()).isEqualTo(6);
		assertThat(count("SELECT count(*) FROM document_event WHERE document_id = CAST(:id AS uuid) AND event_type = 'VERIFIED'", s.id())).isEqualTo(6L);
	}
}
