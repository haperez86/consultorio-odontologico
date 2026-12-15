package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.overlay.SyntheticFormPdf;
import com.sonrisa.documents.templates.TemplateApiIntegrationTest;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/**
 * V18: the field map and the base PDF belong to a template VERSION. Template codes start with V18_ so the transitional global
 * map (only for FID_) never answers: everything below comes from what was persisted with the version. Synthetic data only.
 */
class TemplateFidelityAssetsTest extends DocumentTestSupport {

	@Autowired
	private SonrisaProperties properties;

	private record Draft(String templateId, String versionId, String base) {
	}

	private static String code() {
		return "V18_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
	}

	private String map() throws Exception {
		return JSON.writeValueAsString(SyntheticFormPdf.issuanceConfig());
	}

	private String alteredMap() throws Exception {
		return JSON.writeValueAsString(SyntheticFormPdf.alteredIssuanceConfig());
	}

	/** A DRAFT version with its fields and signers decided but no assets yet. */
	private Draft draft(Actor dentist) throws Exception {
		JsonNode created = upload(dentist, code(), TemplateApiIntegrationTest.syntheticDocx(signaturePlaces(FidelityPdfIntegrationTest.SIGNERS), "DIENTE"));
		return prepare(dentist, created);
	}

	private Draft prepare(Actor dentist, JsonNode created) throws Exception {
		String base = "/api/document-templates/" + created.get("templateId").asString() + "/versions/" + created.get("version").get("id").asString();
		dentist.client().put(base + "/fields", FidelityPdfIntegrationTest.FIELDS).andExpect(status().isOk());
		dentist.client().put(base + "/signers", FidelityPdfIntegrationTest.SIGNERS).andExpect(status().isOk());
		return new Draft(created.get("templateId").asString(), created.get("version").get("id").asString(), base);
	}

	private JsonNode attach(Actor who, Draft d, String mapJson, int expected) throws Exception {
		return JSON.readTree(who.client().put(d.base() + "/fieldmap", mapJson).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}

	private void approve(Actor who, Draft d, int expected) throws Exception {
		who.client().post(d.base() + "/submit", null).andExpect(status().isOk());
		who.client().post(d.base() + "/approve", "{\"signersConfirmed\":true}").andExpect(status().is(expected));
	}

	private Draft approved(Actor dentist) throws Exception {
		Draft d = draft(dentist);
		attach(dentist, d, map(), 200);
		approve(dentist, d, 200);
		return d;
	}

	private Path pathOf(UUID fileId) {
		UUID key = jdbc.sql("SELECT storage_key FROM stored_file WHERE id = :id").param("id", fileId).query(UUID.class).single();
		return Path.of(properties.storage().root()).toAbsolutePath().normalize().resolve(key.toString().substring(0, 2)).resolve(key.toString());
	}

	private UUID baseFileOf(Draft d) {
		return jdbc.sql("SELECT base_pdf_file_id FROM document_template_fidelity WHERE template_version_id = :v")
				.param("v", UUID.fromString(d.versionId())).query(UUID.class).single();
	}

	private int rows(Draft d) {
		return jdbc.sql("SELECT count(*) FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(d.versionId()))
				.query(Integer.class).single();
	}

	private String issuedDocument(Actor dentist, String templateId) throws Exception {
		UUID patient = patient(LocalDate.now().minusYears(30));
		String id = createDocument(dentist, patient, templateId, participants(patientParticipant(), dentistParticipant(dentist.id())), 201).get("id").asString();
		JsonNode doc = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
		assertThat(doc.get("status").asString()).isEqualTo("PENDIENTE_FIRMA");
		return id;
	}

	@Test
	void attachingStoresTheMapAndTheBasePdfWithTheVersionAndAuditsIt() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft d = draft(dentist);
		JsonNode before = JSON.readTree(dentist.client().get(d.base()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(before.get("fidelity").get("state").asString()).isEqualTo("NONE");

		JsonNode view = attach(dentist, d, map(), 200).get("fidelity");
		assertThat(view.get("state").asString()).isEqualTo("PERSISTED");
		assertThat(view.get("frozen").asBoolean()).isFalse();
		assertThat(view.get("fields").asInt()).isPositive();
		assertThat(view.get("fieldmapSha256").asString()).hasSize(64);
		assertThat(view.get("originalSha256").asString()).isEqualTo(
				jdbc.sql("SELECT original_sha256 FROM document_template_version WHERE id = :v").param("v", UUID.fromString(d.versionId())).query(String.class).single());

		byte[] stored = Files.readAllBytes(pathOf(baseFileOf(d)));
		assertThat(com.sonrisa.documents.importer.DocxPackageValidator.sha256(stored)).isEqualTo(view.get("basePdfSha256").asString());
		assertThat(stored.length).isEqualTo(view.get("basePdfSize").asInt());
		assertThat(new String(stored, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");

		// both downloads serve exactly what is persisted; the verification recomputes every hash
		String downloaded = dentist.client().get(d.base() + "/fieldmap").andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(JSON.readTree(downloaded)).isEqualTo(JSON.readTree(map()));
		// streamed asynchronously: headers are enough here, the bytes were compared with the registry above
		var download = dentist.client().get(d.base() + "/base-pdf").andExpect(status().isOk()).andReturn().getResponse();
		assertThat(download.getContentType()).isEqualTo("application/pdf");
		assertThat(download.getHeader("Content-Length")).isEqualTo(String.valueOf(stored.length));
		JsonNode verify = JSON.readTree(dentist.client().get(d.base() + "/fidelity/verify").andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
		assertThat(verify.get("ok").asBoolean()).isTrue();
		assertThat(verify.get("checks")).hasSize(3);

		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'TEMPLATE_FIDELITY_ATTACHED' AND details->>'versionId' = :v")
				.param("v", d.versionId()).query(Integer.class).single()).isEqualTo(1);
		// no content of the map or the PDF is ever audited
		assertThat(jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'TEMPLATE_FIDELITY_ATTACHED' AND details->>'versionId' = :v")
				.param("v", d.versionId()).query(String.class).single()).doesNotContain("Nombre completo");
	}

	@Test
	void issuingUsesTheApprovedVersionAssetsWithoutConvertingAndFreezesTheirHashes() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft d = approved(dentist);
		int conversions = SyntheticFidelityConfig.conversions.get();

		String id = issuedDocument(dentist, d.templateId());
		assertThat(SyntheticFidelityConfig.conversions.get()).as("issuing never regenerates the base PDF").isEqualTo(conversions);

		var row = jdbc.sql("SELECT fieldmap_sha256 m, base_pdf_sha256 b FROM patient_document WHERE id = CAST(:id AS uuid)").param("id", id)
				.query((rs, n) -> new String[] { rs.getString("m"), rs.getString("b") }).single();
		var assets = jdbc.sql("SELECT fieldmap_sha256 m, base_pdf_sha256 b FROM document_template_fidelity WHERE template_version_id = :v")
				.param("v", UUID.fromString(d.versionId())).query((rs, n) -> new String[] { rs.getString("m"), rs.getString("b") }).single();
		assertThat(row).containsExactly(assets);

		// the delivery verification also checks them, and a signature is recorded with the same assets
		JsonNode verification = JSON.readTree(dentist.client().post("/api/patient-documents/" + id + "/verify", null).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(verification.get("valid").asBoolean()).isTrue();
		// the frozen hashes can never be altered afterwards
		assertThatThrownBy(() -> jdbc.sql("UPDATE patient_document SET base_pdf_sha256 = :h WHERE id = CAST(:id AS uuid)").param("h", "b".repeat(64))
				.param("id", id).update()).hasMessageContaining("frozen");
	}

	@Test
	void anApprovedVersionIsImmutableAndAChangeNeedsANewVersion() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft d = approved(dentist);
		String hash = jdbc.sql("SELECT fieldmap_sha256 FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(d.versionId()))
				.query(String.class).single();

		JsonNode refusal = attach(dentist, d, alteredMap(), 409);
		assertThat(refusal.get("detail").asString()).contains("Suba una versión nueva");
		assertThat(jdbc.sql("SELECT fieldmap_sha256 FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(d.versionId()))
				.query(String.class).single()).isEqualTo(hash);
		// the database refuses too, whoever asks
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_fidelity SET converter = 'otro' WHERE template_version_id = :v")
				.param("v", UUID.fromString(d.versionId())).update()).hasMessageContaining("immutable");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(d.versionId()))
				.update()).hasMessageContaining("immutable");
		assertThatThrownBy(() -> jdbc.sql("TRUNCATE document_template_fidelity").update()).hasMessageContaining("never truncated");
	}

	@Test
	void aNewVersionKeepsItsOwnAssetsAndTheOldOnesAndTheirDocumentsStayIntact() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft v1 = approved(dentist);
		String oldDoc = issuedDocument(dentist, v1.templateId());
		String v1Map = jdbc.sql("SELECT fieldmap_sha256 FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(v1.versionId()))
				.query(String.class).single();
		UUID v1File = baseFileOf(v1);

		MockMultipartFile file = new MockMultipartFile("file", "plantilla.docx", "application/octet-stream",
				TemplateApiIntegrationTest.syntheticDocx(signaturePlaces(FidelityPdfIntegrationTest.SIGNERS), "DIENTE"));
		JsonNode created = JSON.readTree(dentist.client().send(MockMvcRequestBuilders.multipart("/api/document-templates/" + v1.templateId() + "/versions").file(file))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
		Draft v2 = prepare(dentist, created);
		assertThat(rows(v2)).isZero();
		attach(dentist, v2, alteredMap(), 200);
		approve(dentist, v2, 200);

		String v2Map = jdbc.sql("SELECT fieldmap_sha256 FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(v2.versionId()))
				.query(String.class).single();
		assertThat(v2Map).isNotEqualTo(v1Map);
		assertThat(baseFileOf(v2)).isNotEqualTo(v1File);
		// version 1 was retired but its assets are exactly the same, and its document still verifies
		assertThat(jdbc.sql("SELECT fieldmap_sha256 FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(v1.versionId()))
				.query(String.class).single()).isEqualTo(v1Map);
		JsonNode verification = JSON.readTree(dentist.client().post("/api/patient-documents/" + oldDoc + "/verify", null).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(verification.get("valid").asBoolean()).isTrue();
		// the historical document can still be signed with the map of ITS version, not the new current one
		assertThat(jdbc.sql("SELECT fieldmap_sha256 FROM patient_document WHERE id = CAST(:id AS uuid)").param("id", oldDoc).query(String.class).single()).isEqualTo(v1Map);

		// recovery of the previous version: reactivated, new documents use its own map again
		dentist.client().post(v1.base() + "/reactivate", null).andExpect(status().isOk());
		String again = issuedDocument(dentist, v1.templateId());
		assertThat(jdbc.sql("SELECT fieldmap_sha256 FROM patient_document WHERE id = CAST(:id AS uuid)").param("id", again).query(String.class).single()).isEqualTo(v1Map);
	}

	@Test
	void aDraftMapCanBeReplacedAndOnlyTheLastOneRemains() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft d = draft(dentist);
		attach(dentist, d, map(), 200);
		String first = jdbc.sql("SELECT fieldmap_sha256 FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(d.versionId()))
				.query(String.class).single();
		attach(dentist, d, alteredMap(), 200);
		assertThat(rows(d)).isEqualTo(1);
		assertThat(jdbc.sql("SELECT fieldmap_sha256 FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(d.versionId()))
				.query(String.class).single()).isNotEqualTo(first);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'TEMPLATE_FIDELITY_ATTACHED' AND details->>'versionId' = :v")
				.param("v", d.versionId()).query(Integer.class).single()).isEqualTo(2);
	}

	@Test
	void aMapThatCannotBeLocatedIsRejectedAndLeavesNothingBehind() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft d = draft(dentist);
		int files = jdbc.sql("SELECT count(*) FROM stored_file").query(Integer.class).single();
		String broken = map().replace("DATOS DEL PACIENTE", "SECCION QUE NO EXISTE");
		assertThat(attach(dentist, d, broken, 422).get("detail").asString()).contains("El mapa no coincide con el PDF");
		attach(dentist, d, "{\"fields\":[]}", 400);
		attach(dentist, d, "[1,2]", 400);
		assertThat(rows(d)).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM stored_file").query(Integer.class).single()).as("no orphan base PDF registered").isEqualTo(files);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'TEMPLATE_FIDELITY_REJECTED' AND details->>'versionId' = :v")
				.param("v", d.versionId()).query(Integer.class).single()).isEqualTo(1);
	}

	@Test
	void missingOrModifiedFilesAreDetectedAndBlockApprovalAndIssuing() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft d = draft(dentist);
		attach(dentist, d, map(), 200);
		Path base = pathOf(baseFileOf(d));
		byte[] good = Files.readAllBytes(base);
		try {
			byte[] bad = good.clone();
			bad[bad.length / 2] ^= 0x55;
			Files.write(base, bad, StandardOpenOption.TRUNCATE_EXISTING);
			JsonNode verify = JSON.readTree(dentist.client().get(d.base() + "/fidelity/verify").andExpect(status().isOk()).andReturn().getResponse()
					.getContentAsString(StandardCharsets.UTF_8));
			assertThat(verify.get("ok").asBoolean()).isFalse();
			dentist.client().post(d.base() + "/submit", null).andExpect(status().isOk());
			String refusal = dentist.client().post(d.base() + "/approve", "{\"signersConfirmed\":true}").andExpect(status().is(409)).andReturn().getResponse()
					.getContentAsString(StandardCharsets.UTF_8);
			assertThat(refusal).contains("integridad");
			assertThat(jdbc.sql("SELECT status FROM document_template_version WHERE id = :v").param("v", UUID.fromString(d.versionId())).query(String.class).single())
					.isEqualTo("IN_REVIEW");
			Files.delete(base);
			assertThat(JSON.readTree(dentist.client().get(d.base() + "/fidelity/verify").andExpect(status().isOk()).andReturn().getResponse()
					.getContentAsString(StandardCharsets.UTF_8)).get("ok").asBoolean()).isFalse();
		}
		finally {
			Files.write(base, good);
		}
		// restored from backup: approvable again
		dentist.client().post(d.base() + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());

		// after approval a later tampering blocks issuing and creates nothing half issued
		UUID patient = patient(LocalDate.now().minusYears(30));
		String doc = createDocument(dentist, patient, d.templateId(), participants(patientParticipant(), dentistParticipant(dentist.id())), 201).get("id").asString();
		byte[] bad = good.clone();
		bad[bad.length / 3] ^= 0x33;
		Files.write(base, bad, StandardOpenOption.TRUNCATE_EXISTING);
		try {
			int code = dentist.client().post("/api/patient-documents/" + doc + "/issue", "{}").andReturn().getResponse().getStatus();
			assertThat(code).isGreaterThanOrEqualTo(400);
			assertThat(statusOf(doc)).isEqualTo("BORRADOR");
		}
		finally {
			Files.write(base, good);
		}
		dentist.client().post("/api/patient-documents/" + doc + "/issue", "{}").andExpect(status().isOk());
	}

	@Test
	void theDatabaseRefusesAssetsOfAnotherVersionOrAnotherDocxOrASharedPdf() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft a = draft(dentist);
		Draft b = draft(dentist);
		attach(dentist, a, map(), 200);
		UUID fileA = baseFileOf(a);
		String sha = jdbc.sql("SELECT base_pdf_sha256 FROM document_template_fidelity WHERE template_version_id = :v").param("v", UUID.fromString(a.versionId()))
				.query(String.class).single();
		String insert = """
				INSERT INTO document_template_fidelity (template_version_id, original_sha256, fieldmap, fieldmap_sha256, base_pdf_file_id, base_pdf_sha256,
				       base_pdf_size, converter, created_by)
				SELECT :v, :o, '{}'::jsonb, :h, :f, :s, base_pdf_size, 'x', created_by FROM document_template_fidelity WHERE template_version_id = :a""";
		// version B pointing at A's base PDF (one stored PDF belongs to exactly one version)
		assertThatThrownBy(() -> jdbc.sql(insert).param("v", UUID.fromString(b.versionId())).param("o", originalOf(b)).param("h", "c".repeat(64))
				.param("f", fileA).param("s", sha).param("a", UUID.fromString(a.versionId())).update()).hasMessageContaining("document_template_fidelity_pdf_unique");
		// a PDF "made from" some other DOCX
		attach(dentist, b, map(), 200);
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_fidelity SET original_sha256 = :o WHERE template_version_id = :v").param("o", "d".repeat(64))
				.param("v", UUID.fromString(b.versionId())).update()).hasMessageContaining("same version");
		// a hash that does not match the stored file
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_fidelity SET base_pdf_sha256 = :h WHERE template_version_id = :v").param("h", "e".repeat(64))
				.param("v", UUID.fromString(b.versionId())).update()).hasMessageContaining("does not match");
		// the assets cannot be moved to another version
		assertThatThrownBy(() -> jdbc.sql("UPDATE document_template_fidelity SET template_version_id = :n WHERE template_version_id = :v")
				.param("n", UUID.fromString(a.versionId())).param("v", UUID.fromString(b.versionId())).update()).isInstanceOf(Exception.class);
	}

	private String originalOf(Draft d) {
		return jdbc.sql("SELECT original_sha256 FROM document_template_version WHERE id = :v").param("v", UUID.fromString(d.versionId())).query(String.class).single();
	}

	@Test
	void concurrentAttachesNeverMixComponentsOfTwoMaps() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft d = draft(dentist);
		String one = map();
		String two = alteredMap();
		ExecutorService pool = Executors.newFixedThreadPool(4);
		try {
			List<Callable<Integer>> jobs = new java.util.ArrayList<>();
			for (int i = 0; i < 6; i++) {
				String body = i % 2 == 0 ? one : two;
				jobs.add(() -> dentist.client().put(d.base() + "/fieldmap", body).andReturn().getResponse().getStatus());
			}
			for (Future<Integer> f : pool.invokeAll(jobs)) {
				assertThat(f.get()).isEqualTo(200);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(rows(d)).isEqualTo(1);
		JsonNode verify = JSON.readTree(dentist.client().get(d.base() + "/fidelity/verify").andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
		assertThat(verify.get("ok").asBoolean()).as("map, base PDF and DOCX of the surviving row agree").isTrue();
		assertThat(Files.exists(pathOf(baseFileOf(d)))).isTrue();
	}

	@Test
	void versionsWithoutAssetsKeepWorkingThroughTheTransitionalMapAndAreMarkedLegacy() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + "OLD_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(),
				FidelityPdfIntegrationTest.FIELDS, FidelityPdfIntegrationTest.SIGNERS, "DIENTE");
		String versionId = jdbc.sql("SELECT id FROM document_template_version WHERE template_id = CAST(:t AS uuid)").param("t", template).query(String.class).single();
		JsonNode view = JSON.readTree(dentist.client().get("/api/document-templates/" + template + "/versions/" + versionId).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(view.get("fidelity").get("state").asString()).isEqualTo("LEGACY");
		String id = issuedDocument(dentist, template);
		assertThat(jdbc.sql("SELECT base_pdf_sha256 FROM patient_document WHERE id = CAST(:id AS uuid)").param("id", id).query(String.class).single())
				.as("a transitional issue still freezes what it was made with").hasSize(64);
		// a retired legacy version can still be given persisted assets only while it was never approved: this one was, so 409
		dentist.client().put("/api/document-templates/" + template + "/versions/" + versionId + "/fieldmap", map()).andExpect(status().isConflict());
	}

	@Test
	void onlyWhoManagesTemplatesCanAttachOrVerify() throws Exception {
		Actor dentist = actor("DENTIST");
		Draft d = draft(dentist);
		Actor assistant = actor("ASSISTANT");
		assistant.client().put(d.base() + "/fieldmap", map()).andExpect(status().isForbidden());
		assistant.client().get(d.base() + "/fidelity/verify").andExpect(status().isForbidden());
		assistant.client().get(d.base() + "/base-pdf").andExpect(status().isForbidden());
		assertThat(rows(d)).isZero();
	}
}
