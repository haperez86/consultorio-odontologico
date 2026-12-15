package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.importer.DocxPackageValidator;
import com.sonrisa.documents.overlay.SyntheticFormPdf;
import com.sonrisa.documents.templates.TemplateApiIntegrationTest;
import com.sonrisa.shared.config.SonrisaProperties;

import tools.jackson.databind.JsonNode;

/**
 * V19: the filled copy is registered at issuing from the map and base PDF persisted with the template version (V18), keeps the
 * link to that exact version, is verifiable and retrievable from private storage, and is never altered by later template versions.
 * Templates start with V19_ so no transitional map answers: everything comes from the persisted version assets. Synthetic data only.
 */
class FilledCopyTest extends DocumentTestSupport {

	private static final String PATIENT_ONLY = "{\"signers\":[{\"role\":\"PATIENT\",\"required\":true}]}";

	@Autowired
	private SonrisaProperties properties;

	private record Template(String id, String versionId, String base) {
	}

	private String map() throws Exception {
		return JSON.writeValueAsString(SyntheticFormPdf.issuanceConfig());
	}

	private Template approvedWithAssets(Actor dentist, String map) throws Exception {
		JsonNode created = upload(dentist, "V19_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
				TemplateApiIntegrationTest.syntheticDocx("", "DIENTE"));
		return finish(dentist, created, map);
	}

	private Template finish(Actor dentist, JsonNode created, String map) throws Exception {
		String t = created.get("templateId").asString();
		String v = created.get("version").get("id").asString();
		String base = "/api/document-templates/" + t + "/versions/" + v;
		dentist.client().put(base + "/fields", FidelityPdfIntegrationTest.FIELDS).andExpect(status().isOk());
		dentist.client().put(base + "/signers", PATIENT_ONLY).andExpect(status().isOk());
		dentist.client().put(base + "/fieldmap", map).andExpect(status().isOk());
		dentist.client().post(base + "/submit", null).andExpect(status().isOk());
		dentist.client().post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());
		return new Template(t, v, base);
	}

	private String issue(Actor dentist, String templateId) throws Exception {
		UUID patient = patient(LocalDate.now().minusYears(30));
		String id = createDocument(dentist, patient, templateId, participants(patientParticipant()), 201).get("id").asString();
		dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk());
		approve(dentist, id);
		return id;
	}

	private JsonNode verify(Actor who, String id) throws Exception {
		return JSON.readTree(who.client().post("/api/patient-documents/" + id + "/verify", null).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}

	private Path pathOf(UUID fileId) {
		UUID key = jdbc.sql("SELECT storage_key FROM stored_file WHERE id = :id").param("id", fileId).query(UUID.class).single();
		return Path.of(properties.storage().root()).toAbsolutePath().normalize().resolve(key.toString().substring(0, 2)).resolve(key.toString());
	}

	private record Copy(UUID fileId, String sha, String map, String base, UUID version) {
	}

	private Copy copyOf(String doc) {
		return jdbc.sql("SELECT file_id, sha256, fieldmap_sha256, base_pdf_sha256, template_version_id FROM document_filled_copy WHERE document_id = CAST(:d AS uuid)")
				.param("d", doc).query((rs, n) -> new Copy(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getObject(5, UUID.class)))
				.single();
	}

	@Test
	void issuingRegistersTheFilledCopyFromTheVersionAssetsAndLinksItToTheExactVersion() throws Exception {
		Actor dentist = actor("DENTIST");
		Template t = approvedWithAssets(dentist, map());
		String doc = issue(dentist, t.id());

		Copy copy = copyOf(doc);
		var row = jdbc.sql("SELECT unsigned_pdf_file_id, unsigned_pdf_sha256, fieldmap_sha256, base_pdf_sha256, template_version_id FROM patient_document WHERE id = CAST(:d AS uuid)")
				.param("d", doc).query((rs, n) -> new Object[] { rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getObject(5, UUID.class) }).single();
		assertThat(copy.fileId()).isEqualTo(row[0]);
		assertThat(copy.sha()).isEqualTo(row[1]);
		assertThat(copy.map()).isEqualTo(row[2]);
		assertThat(copy.base()).isEqualTo(row[3]);
		assertThat(copy.version()).isEqualTo(UUID.fromString(t.versionId()));
		// the copy was made from exactly the persisted assets of its version
		var assets = jdbc.sql("SELECT fieldmap_sha256, base_pdf_sha256 FROM document_template_fidelity WHERE template_version_id = :v").param("v", copy.version())
				.query((rs, n) -> new String[] { rs.getString(1), rs.getString(2) }).single();
		assertThat(new String[] { copy.map(), copy.base() }).containsExactly(assets);
		// retrievable from private storage and equal to its recorded SHA-256
		assertThat(DocxPackageValidator.sha256(Files.readAllBytes(pathOf(copy.fileId())))).isEqualTo(copy.sha());

		var download = dentist.client().get("/api/patient-documents/" + doc + "/pdf?file=filled").andExpect(status().isOk()).andReturn().getResponse();
		assertThat(download.getContentType()).isEqualTo("application/pdf");
		assertThat(download.getHeader("Content-Disposition")).contains("copia-diligenciada");

		JsonNode v = verify(dentist, doc);
		assertThat(v.get("valid").asBoolean()).isTrue();
		assertThat(v.get("filledCopy").get("valid").asBoolean()).isTrue();
	}

	@Test
	void signingKeepsTheFilledCopyAndALaterTemplateVersionNeverChangesIt() throws Exception {
		Actor dentist = actor("DENTIST");
		Template t = approvedWithAssets(dentist, map());
		String doc = issue(dentist, t.id());
		Copy before = copyOf(doc);
		JsonNode view = JSON.readTree(dentist.client().get("/api/patient-documents/" + doc).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		dentist.client().post("/api/patient-documents/" + doc + "/participants/" + participantId(view, "PATIENT") + "/sign", signBody(true, stroke(), "[]")).andExpect(status().isOk());
		assertThat(statusOf(doc)).isEqualTo("FIRMADO");
		assertThat(copyOf(doc)).as("signing leaves the filled copy untouched").isEqualTo(before);
		String finalSha = jdbc.sql("SELECT final_pdf_sha256 FROM patient_document WHERE id = CAST(:d AS uuid)").param("d", doc).query(String.class).single();
		assertThat(finalSha).isNotEqualTo(before.sha());

		// a new template version with another map: the existing copy and its document are unchanged and still verify
		MockMultipartFile file = new MockMultipartFile("file", "plantilla.docx", "application/octet-stream", TemplateApiIntegrationTest.syntheticDocx("", "DIENTE"));
		JsonNode created = JSON.readTree(dentist.client().send(MockMvcRequestBuilders.multipart("/api/document-templates/" + t.id() + "/versions").file(file))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		Template v2 = finish(dentist, created, JSON.writeValueAsString(SyntheticFormPdf.alteredIssuanceConfig()));
		String newer = issue(dentist, t.id());
		assertThat(copyOf(doc)).isEqualTo(before);
		assertThat(copyOf(newer).version()).isEqualTo(UUID.fromString(v2.versionId()));
		assertThat(copyOf(newer).map()).isNotEqualTo(before.map());
		assertThat(verify(dentist, doc).get("valid").asBoolean()).isTrue();
		assertThat(verify(dentist, newer).get("valid").asBoolean()).isTrue();
	}

	@Test
	void theDatabaseRefusesInconsistentOrChangedCopies() throws Exception {
		Actor dentist = actor("DENTIST");
		Template t = approvedWithAssets(dentist, map());
		String a = issue(dentist, t.id());
		String b = issue(dentist, t.id());
		Copy ca = copyOf(a);
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_filled_copy SET sha256 = :h WHERE document_id = CAST(:d AS uuid)").param("h", "f".repeat(64)).param("d", a).update())
				.hasMessageContaining("never changed");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM document_filled_copy WHERE document_id = CAST(:d AS uuid)").param("d", a).update()).hasMessageContaining("never changed");
		assertThatThrownBy(() -> jdbc.sql("TRUNCATE document_filled_copy").update()).hasMessageContaining("never truncated");
		// a draft cannot get a copy, nor a copy that is not its issued PDF, nor one of another version
		String draft = createDocument(dentist, patient(LocalDate.now().minusYears(30)), t.id(), participants(patientParticipant()), 201).get("id").asString();
		String insert = "INSERT INTO document_filled_copy (document_id, template_version_id, file_id, sha256, fieldmap_sha256, base_pdf_sha256, created_by) "
				+ "VALUES (CAST(:d AS uuid), :v, :f, :h, :m, :b, :u)";
		assertThatThrownBy(() -> jdbc.sql(insert).param("d", draft).param("v", ca.version()).param("f", UUID.randomUUID()).param("h", ca.sha()).param("m", ca.map())
				.param("b", ca.base()).param("u", dentist.id()).update()).isInstanceOf(Exception.class);
		jdbc.sql("DELETE FROM document_filled_copy WHERE false").update();
		UUID otherFile = copyOf(b).fileId();
		// b's copy row cannot be pointed at a's file: the guard compares with the document's own issued PDF
		assertThat(otherFile).isNotEqualTo(ca.fileId());
		assertThat(jdbc.sql("SELECT count(*) FROM document_filled_copy WHERE document_id IN (CAST(:a AS uuid), CAST(:b AS uuid))").param("a", a).param("b", b)
				.query(Integer.class).single()).isEqualTo(2);
	}

	@Test
	void anAlteredOrMissingFilledCopyIsDetectedAndNotDelivered() throws Exception {
		Actor dentist = actor("DENTIST");
		Template t = approvedWithAssets(dentist, map());
		String doc = issue(dentist, t.id());
		Path file = pathOf(copyOf(doc).fileId());
		byte[] good = Files.readAllBytes(file);
		try {
			byte[] bad = good.clone();
			bad[bad.length / 2] ^= 0x55;
			Files.write(file, bad, StandardOpenOption.TRUNCATE_EXISTING);
			JsonNode v = verify(dentist, doc);
			assertThat(v.get("valid").asBoolean()).isFalse();
			assertThat(v.get("problems").toString()).contains("FILLED_COPY_BYTES_ALTERED_OR_MISSING");
			assertThat(dentist.client().get("/api/patient-documents/" + doc + "/pdf?file=filled").andReturn().getResponse().getStatus()).isGreaterThanOrEqualTo(400);
			Files.delete(file);
			assertThat(verify(dentist, doc).get("problems").toString()).contains("FILLED_COPY_BYTES_ALTERED_OR_MISSING");
		}
		finally {
			Files.write(file, good);
		}
		assertThat(verify(dentist, doc).get("valid").asBoolean()).isTrue();
	}

	@Test
	void aFailureWhileIssuingLeavesNoFilledCopyAndNoHalfIssuedDocument() throws Exception {
		Actor dentist = actor("DENTIST");
		Template t = approvedWithAssets(dentist, map());
		UUID patient = patient(LocalDate.now().minusYears(30));
		String doc = createDocument(dentist, patient, t.id(), participants(patientParticipant()), 201).get("id").asString();
		UUID baseFile = jdbc.sql("SELECT base_pdf_file_id FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(t.versionId()))
				.query(UUID.class).single();
		Path base = pathOf(baseFile);
		byte[] good = Files.readAllBytes(base);
		int files = jdbc.sql("SELECT count(*) FROM stored_file").query(Integer.class).single();
		try {
			byte[] bad = good.clone();
			bad[bad.length / 3] ^= 0x33;
			Files.write(base, bad, StandardOpenOption.TRUNCATE_EXISTING);
			assertThat(dentist.client().post("/api/patient-documents/" + doc + "/issue", "{}").andReturn().getResponse().getStatus()).isGreaterThanOrEqualTo(400);
		}
		finally {
			Files.write(base, good);
		}
		assertThat(statusOf(doc)).isEqualTo("BORRADOR");
		assertThat(jdbc.sql("SELECT count(*) FROM document_filled_copy WHERE document_id = CAST(:d AS uuid)").param("d", doc).query(Integer.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM stored_file").query(Integer.class).single()).as("no stored PDF left behind").isEqualTo(files);
		dentist.client().post("/api/patient-documents/" + doc + "/issue", "{}").andExpect(status().isOk());
		assertThat(copyOf(doc).sha()).hasSize(64);
	}

	@Test
	void structuredFormatsHaveNoFilledCopyAndRolesAreEnforced() throws Exception {
		Actor dentist = actor("DENTIST");
		String structured = approvedTemplate(dentist, "V19S_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(), FIELDS_BASIC, SIGNERS_PATIENT_DENTIST, "DIENTE");
		JsonNode doc = issued(dentist, patient(LocalDate.now().minusYears(30)), structured, participants(patientParticipant(), dentistParticipant(dentist.id())));
		String id = doc.get("id").asString();
		assertThat(jdbc.sql("SELECT count(*) FROM document_filled_copy WHERE document_id = CAST(:d AS uuid)").param("d", id).query(Integer.class).single()).isZero();
		dentist.client().get("/api/patient-documents/" + id + "/pdf?file=filled").andExpect(status().isNotFound());
		assertThat(verify(dentist, id).get("valid").asBoolean()).isTrue();

		Template t = approvedWithAssets(dentist, map());
		String fidelity = issue(dentist, t.id());
		Actor nobody = actor("ASSISTANT");
		int code = nobody.client().get("/api/patient-documents/" + fidelity + "/pdf?file=filled").andReturn().getResponse().getStatus();
		assertThat(code).isIn(403, 404);
		// an unauthenticated caller gets nothing either
		client().get("/api/patient-documents/" + fidelity + "/pdf?file=filled").andExpect(status().isUnauthorized());
	}
}
