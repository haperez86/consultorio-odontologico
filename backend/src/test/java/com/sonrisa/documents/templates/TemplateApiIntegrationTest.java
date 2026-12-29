package com.sonrisa.documents.templates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Template library API with a completely synthetic DOCX (no clinic wording anywhere). */
public class TemplateApiIntegrationTest extends AbstractIntegrationTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String NS = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" "
			+ "xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\" "
			+ "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" "
			+ "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
			+ "xmlns:wps=\"http://schemas.microsoft.com/office/word/2010/wordprocessingShape\" "
			+ "xmlns:v=\"urn:schemas-microsoft-com:vml\"";

	public static String paragraph(String text) {
		return "<w:p><w:r><w:t xml:space=\"preserve\">" + text + "</w:t></w:r></w:p>";
	}

	public static String signatureBox(String caption) {
		String box = "<w:txbxContent><w:p><w:r><w:t>" + caption + "</w:t></w:r></w:p></w:txbxContent>";
		return "<w:p><w:r><mc:AlternateContent><mc:Choice Requires=\"wps\"><w:drawing><wp:anchor><a:graphic><a:graphicData>"
				+ "<wps:wsp><wps:txbx>" + box + "</wps:txbx></wps:wsp></a:graphicData></a:graphic></wp:anchor></w:drawing></mc:Choice>"
				+ "<mc:Fallback><w:pict><v:shape><v:textbox>" + box + "</v:textbox></v:shape></w:pict></mc:Fallback>"
				+ "</mc:AlternateContent></w:r></w:p>";
	}

	private static String controlTable(String target) {
		String row = "<w:tr>" + "<w:tc>" + paragraph("FECHA") + "</w:tc><w:tc>" + paragraph("PROCEDIMIENTO") + "</w:tc><w:tc>"
				+ paragraph(target) + "</w:tc><w:tc>" + paragraph("FIRMA PACIENTE") + "</w:tc></w:tr>";
		String empty = "<w:tr><w:tc><w:p/></w:tc><w:tc><w:p/></w:tc><w:tc><w:p/></w:tc><w:tc><w:p/></w:tc></w:tr>";
		return "<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"4000\"/><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"3000\"/></w:tblGrid>"
				+ row + empty + empty + "</w:tbl>";
	}

	public static byte[] syntheticDocx(String bodyExtra) throws Exception {
		return syntheticDocx(bodyExtra, "DIENTE");
	}

	/** {@code target} is the header of the third column of the session-control table: DIENTE or ALAMBRE. */
	public static byte[] syntheticDocx(String bodyExtra, String target) throws Exception {
		String document = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document " + NS + "><w:body>"
				+ paragraph("Documento sintetico de prueba") + paragraph("Nombre del paciente: ________")
				+ paragraph("Etiqueta inventada: ________") + paragraph("Fecha: ________") + bodyExtra
				+ signatureBox("Firma del paciente") + controlTable(target)
				+ "<w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/><w:pgMar w:top=\"1800\" w:right=\"1080\" w:bottom=\"1200\" w:left=\"1080\"/></w:sectPr>"
				+ "</w:body></w:document>";
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
			zip.write("<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>".getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
			zip.putNextEntry(new ZipEntry("word/document.xml"));
			zip.write(document.getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		return out.toByteArray();
	}

	private static String sha256(byte[] bytes) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	private ApiClient dentist() throws Exception {
		return loggedIn(createUser("DENTIST"));
	}

	private JsonNode upload(ApiClient client, String code, byte[] docx, int expectedStatus) throws Exception {
		MockMultipartFile file = new MockMultipartFile("file", "plantilla-sintetica.docx",
				"application/octet-stream", docx);
		MvcResult result = client.send(MockMvcRequestBuilders.multipart("/api/document-templates").file(file)
				.param("code", code).param("name", "Plantilla sintetica").param("docClass", "PROCEDURE_CONSENT"))
				.andExpect(status().is(expectedStatus)).andReturn();
		return JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	private JsonNode newVersion(ApiClient client, String templateId, byte[] docx) throws Exception {
		MockMultipartFile file = new MockMultipartFile("file", "plantilla-sintetica.docx", "application/octet-stream", docx);
		MvcResult result = client.send(MockMvcRequestBuilders.multipart("/api/document-templates/" + templateId + "/versions").file(file))
				.andExpect(status().isCreated()).andReturn();
		return JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	private static String path(JsonNode version) {
		return "/api/document-templates/" + version.get("templateId").asString() + "/versions/" + version.get("version").get("id").asString();
	}

	@Test
	void uploadStoresTheOriginalDetectsFieldsAndSigningPlacesAndStartsAsDraft() throws Exception {
		ApiClient client = dentist();
		byte[] docx = syntheticDocx("");
		JsonNode version = upload(client, "SYNTH_UPLOAD", docx, 201);

		assertThat(version.get("version").get("status").asString()).isEqualTo("DRAFT");
		assertThat(version.get("version").get("originalSha256").asString()).isEqualTo(sha256(docx));
		assertThat(version.get("contentIntact").asBoolean()).isTrue();
		assertThat(version.get("hasSessionControls").asBoolean()).isTrue();
		JsonNode fields = version.get("fields");
		assertThat(fields).anySatisfy(f -> {
			assertThat(f.get("key").asString()).isEqualTo("patient_name");
			assertThat(f.get("source").asString()).isEqualTo("PATIENT");
			assertThat(f.get("required").asBoolean()).isFalse();
		});
		assertThat(fields).anySatisfy(f -> {
			assertThat(f.get("source").asString()).isEqualTo("MANUAL");
			assertThat(f.get("label").asString()).isEqualTo("Etiqueta inventada");
		});
		// Nothing is mandatory or decided on the clinic's behalf: no field required and no signer role yet.
		assertThat(fields).noneMatch(f -> f.get("required").asBoolean());
		assertThat(version.get("signers")).isEmpty();
		assertThat(version.get("suggestedSigners")).anySatisfy(s -> assertThat(s.get("role").asString()).isEqualTo("PATIENT"));

		// The untouched original comes back byte for byte and the access is audited.
		// The body is streamed asynchronously, so the response is read after the async dispatch.
		MvcResult started = client.get(path(version) + "/original")
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted()).andReturn();
		mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk())
				.andExpect(content().bytes(docx)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
						.header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'TEMPLATE_ORIGINAL_DOWNLOADED'").query(Long.class).single())
				.isEqualTo(1L);
	}

	@Test
	void uploadKeepsDeclarationsOutOfTheFieldsAndTypesDateBlanksAsDates() throws Exception {
		ApiClient client = dentist();
		byte[] docx = syntheticDocx(paragraph("Comprendo que debo:") + paragraph("Firma: ____")
				+ paragraph("Fecha de ingreso: __/__/____") + paragraph("Fecha: DD/MM/AAAA") + paragraph("Nombre: ____ Firma: ____"));

		JsonNode fields = upload(client, "SYNTH_REVIEW", docx, 201).get("fields");

		assertThat(fields).extracting(f -> f.get("key").asString()).doesNotContain("comprendo_que_debo", "firma");
		assertThat(fields).anySatisfy(f -> {
			assertThat(f.get("label").asString()).isEqualTo("Fecha de ingreso");
			assertThat(f.get("type").asString()).isEqualTo("DATE");
		});
		assertThat(fields).anySatisfy(f -> {
			assertThat(f.get("key").asString()).isEqualTo("document_date");
			assertThat(f.get("type").asString()).isEqualTo("DATE");
		});
		assertThat(fields).noneMatch(f -> f.get("required").asBoolean());
	}

	@Test
	void aNewVersionKeepsTheKeysOfThePreviousOneAndTheReviewIsReadableFromTheDraft() throws Exception {
		ApiClient client = dentist();
		byte[] docx = syntheticDocx(paragraph("Comprendo que debo:") + paragraph("Antecedente especial: ____")
				+ paragraph("Fecha: __/__/____"));
		JsonNode v1 = upload(client, "SYNTH_KEYS", docx, 201);
		java.util.List<String> keys1 = v1.get("fields").valueStream().map(f -> f.get("key").asString()).toList();

		// The same document again as a new version: identical keys, in the same order, nothing new.
		JsonNode v2 = newVersion(client, v1.get("templateId").asString(), docx);
		assertThat(v2.get("fields").valueStream().map(f -> f.get("key").asString()).toList()).isEqualTo(keys1);

		// The review is a read-only view of the stored original: declarations discarded, ambiguous fields pending.
		JsonNode review = JSON.readTree(client.get(path(v2) + "/import-review").andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(review.get("review").get("notes")).anySatisfy(n -> assertThat(n.get("code").asString()).isEqualTo("SENTENCE"));
		assertThat(review.get("review").get("fields")).anySatisfy(f -> {
			assertThat(f.get("label").asString()).isEqualTo("Antecedente especial");
			assertThat(f.get("recognized").asBoolean()).isFalse();
		});
		assertThat(review.get("review").get("dates")).isNotEmpty();
		assertThat(review.get("pdfMeasured").asBoolean()).isFalse();
		// The view changes nothing: the draft is as it was.
		assertThat(JSON.readTree(client.get(path(v2)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
				.get("fields").size()).isEqualTo(keys1.size());
	}

	@Test
	void theImportReviewIsOnlyForTemplateManagers() throws Exception {
		JsonNode v = upload(dentist(), "SYNTH_REVPERM", syntheticDocx(""), 201);
		loggedIn(createUser("ASSISTANT")).get(path(v) + "/import-review").andExpect(status().isForbidden());
	}

	@Test
	void permissionsFollowTheProvisionalMatrix() throws Exception {
		byte[] docx = syntheticDocx("");
		ApiClient assistant = loggedIn(createUser("ASSISTANT"));
		assistant.get("/api/document-templates").andExpect(status().isForbidden());
		MockMultipartFile file = new MockMultipartFile("file", "p.docx", "application/octet-stream", docx);
		assistant.send(MockMvcRequestBuilders.multipart("/api/document-templates").file(file).param("code", "SYNTH_NOPE")
				.param("name", "x").param("docClass", "OTHER")).andExpect(status().isForbidden());

		// The administrator loads and organizes templates but cannot approve them or read patient documents.
		ApiClient admin = loggedIn(createUser("ADMIN"));
		JsonNode version = upload(admin, "SYNTH_ADMIN", docx, 201);
		admin.post(path(version) + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isForbidden());
		admin.get("/api/document-templates").andExpect(status().isOk());
	}

	@Test
	void aFormatWithoutDetectedSigningPlacesIsNotApprovedUntilSomeoneIsAddedToSign() throws Exception {
		ApiClient client = dentist();
		JsonNode version = upload(client, "SYNTH_UNSIGNED", docxWithoutSigningPlace(), 201);
		String base = path(version);
		client.post(base + "/submit", null).andExpect(status().isOk());

		client.post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isUnprocessableEntity());

		client.post(base + "/return", "{\"reason\":\"Sin firmantes\"}").andExpect(status().isOk());
		// Optional here: a required signer also needs a signature area in the field map, which this format lacks.
		client.put(base + "/signers", "{\"signers\":[{\"role\":\"PATIENT\",\"required\":false}]}").andExpect(status().isOk());
		client.post(base + "/submit", null).andExpect(status().isOk());
		client.post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());
	}

	private static byte[] docxWithoutSigningPlace() throws Exception {
		String document = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document " + NS + "><w:body>"
				+ paragraph("Documento sintetico sin lugar de firma") + "</w:body></w:document>";
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
			zip.write("<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>"
					.getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
			zip.putNextEntry(new ZipEntry("word/document.xml"));
			zip.write(document.getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		return out.toByteArray();
	}

	@Test
	void reviewWorkflowRequiresDecidedSignersAndFreezesTheApprovedVersion() throws Exception {
		ApiClient client = dentist();
		JsonNode v1 = upload(client, "SYNTH_FLOW", syntheticDocx(""), 201);
		String base = path(v1);

		client.post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isConflict());
		client.put(base + "/fields", "{\"fields\":[{\"key\":\"patient_name\",\"label\":\"Nombre\",\"type\":\"TEXT\",\"required\":true,\"source\":\"PATIENT\"}]}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.fields.length()").value(1))
				.andExpect(jsonPath("$.fields[0].required").value(true));
		client.put(base + "/fields", "{\"fields\":[{\"key\":\"Bad Key\",\"label\":\"x\",\"type\":\"TEXT\",\"required\":false,\"source\":\"MANUAL\"}]}")
				.andExpect(status().isBadRequest());
		client.put(base + "/fields", "{\"fields\":[{\"key\":\"choice\",\"label\":\"x\",\"type\":\"SINGLE_CHOICE\",\"required\":false,\"source\":\"MANUAL\"}]}")
				.andExpect(status().isBadRequest());
		client.post(base + "/submit", null).andExpect(status().isOk()).andExpect(jsonPath("$.version.status").value("IN_REVIEW"));
		// Frozen while in review: no more edits.
		client.put(base + "/fields", "{\"fields\":[]}").andExpect(status().isConflict());
		client.put(base + "/signers", "{\"signers\":[{\"role\":\"PATIENT\",\"required\":true}]}").andExpect(status().isConflict());

		// The signing place printed in the template has no decided role yet, and the confirmation is explicit.
		client.post(base + "/approve", "{\"signersConfirmed\":false}").andExpect(status().isBadRequest());
		client.post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isUnprocessableEntity());

		client.post(base + "/return", "{\"reason\":\"Falta definir firmantes\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.version.status").value("DRAFT"));
		client.put(base + "/signers", "{\"signers\":[{\"role\":\"PATIENT\",\"required\":true},{\"role\":\"WITNESS\",\"required\":false}]}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.signers.length()").value(2));
		client.put(base + "/signers", "{\"signers\":[{\"role\":\"PATIENT\",\"required\":true},{\"role\":\"PATIENT\",\"required\":false}]}")
				.andExpect(status().isBadRequest());
		client.post(base + "/submit", null).andExpect(status().isOk());
		client.post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk())
				.andExpect(jsonPath("$.version.status").value("CURRENT")).andExpect(jsonPath("$.version.approvedAt").isNotEmpty());
		client.put(base + "/fields", "{\"fields\":[]}").andExpect(status().isConflict());

		// A second version replaces the first one once approved: exactly one CURRENT remains.
		JsonNode v2 = newVersion(client, v1.get("templateId").asString(), syntheticDocx(paragraph("Cambio sintetico")));
		assertThat(v2.get("version").get("versionNo").asInt()).isEqualTo(2);
		String base2 = path(v2);
		client.put(base2 + "/signers", "{\"signers\":[{\"role\":\"PATIENT\",\"required\":true}]}").andExpect(status().isOk());
		client.post(base2 + "/submit", null).andExpect(status().isOk());
		client.post(base2 + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());
		assertThat(jdbc.sql("SELECT status FROM document_template_version WHERE id = CAST(:id AS uuid)")
				.param("id", v1.get("version").get("id").asString()).query(String.class).single()).isEqualTo("INACTIVE");
		assertThat(jdbc.sql("SELECT count(*) FROM document_template_version WHERE template_id = CAST(:t AS uuid) AND status = 'CURRENT'")
				.param("t", v1.get("templateId").asString()).query(Long.class).single()).isEqualTo(1L);
		client.get("/api/document-templates").andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.code=='SYNTH_FLOW')].currentVersionNo").value(2));
		client.post(base2 + "/deactivate", null).andExpect(status().isOk()).andExpect(jsonPath("$.version.status").value("INACTIVE"));
	}

	@Test
	void approvalRecordsValidityAndVersionsAndTemplatesCanBeReactivated() throws Exception {
		ApiClient client = dentist();
		JsonNode v1 = upload(client, "SYNTH_LIFE", syntheticDocx(""), 201);
		String base = path(v1);
		String templateId = v1.get("templateId").asString();
		client.put(base + "/signers", "{\"signers\":[{\"role\":\"PATIENT\",\"required\":true}]}").andExpect(status().isOk());
		client.post(base + "/submit", null).andExpect(status().isOk());

		// Validity must make sense; nothing is approved by a rejected request.
		// Two days back: the clinic's day can trail the JVM's UTC day by one.
		String past = java.time.LocalDate.now().minusDays(2).toString();
		String from = java.time.LocalDate.now().toString();
		String until = java.time.LocalDate.now().plusYears(1).toString();
		client.post(base + "/approve", "{\"signersConfirmed\":true,\"validUntil\":\"" + past + "\"}").andExpect(status().isBadRequest());
		client.post(base + "/approve", "{\"signersConfirmed\":true,\"validFrom\":\"" + until + "\",\"validUntil\":\"" + from + "\"}")
				.andExpect(status().isBadRequest());
		client.post(base + "/approve", "{\"signersConfirmed\":true,\"validFrom\":\"" + from + "\",\"validUntil\":\"" + until + "\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.version.validUntil").value(until))
				.andExpect(jsonPath("$.version.approvedByName").isNotEmpty());

		// A second version takes over; the first one can come back and the second then retires.
		JsonNode v2 = newVersion(client, templateId, syntheticDocx(paragraph("Cambio sintetico")));
		String base2 = path(v2);
		client.put(base2 + "/signers", "{\"signers\":[{\"role\":\"PATIENT\",\"required\":true}]}").andExpect(status().isOk());
		client.post(base2 + "/submit", null).andExpect(status().isOk());
		client.post(base2 + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());
		client.post(base2 + "/reactivate", null).andExpect(status().isConflict());   // already CURRENT
		client.post(base + "/reactivate", null).andExpect(status().isOk()).andExpect(jsonPath("$.version.status").value("CURRENT"));
		assertThat(jdbc.sql("SELECT status FROM document_template_version WHERE id = CAST(:id AS uuid)")
				.param("id", v2.get("version").get("id").asString()).query(String.class).single()).isEqualTo("INACTIVE");
		assertThat(jdbc.sql("SELECT count(*) FROM document_template_version WHERE template_id = CAST(:t AS uuid) AND status = 'CURRENT'")
				.param("t", templateId).query(Long.class).single()).isEqualTo(1L);

		// A version that was never approved cannot be reactivated.
		JsonNode v3 = newVersion(client, templateId, syntheticDocx(paragraph("Otro cambio")));
		client.post(path(v3) + "/reactivate", null).andExpect(status().isConflict());

		// The whole template can be switched off and on without touching its versions.
		client.post("/api/document-templates/" + templateId + "/deactivate", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(false));
		client.post("/api/document-templates/" + templateId + "/activate", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(true));
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type IN ('TEMPLATE_VERSION_REACTIVATED', 'TEMPLATE_ACTIVATION_CHANGED')")
				.query(Long.class).single()).isGreaterThanOrEqualTo(3L);

		// Whoever only maintains templates cannot approve, reactivate or switch templates.
		ApiClient admin = loggedIn(createUser("ADMIN"));
		admin.post(base + "/reactivate", null).andExpect(status().isForbidden());
		admin.post("/api/document-templates/" + templateId + "/deactivate", null).andExpect(status().isForbidden());
	}

	@Test
	void unsafeFilesAreRejectedWithoutEchoingTheirContentAndAreAudited() throws Exception {
		ApiClient client = dentist();
		JsonNode notDocx = upload(client, "SYNTH_BAD1", "esto no es un docx".getBytes(StandardCharsets.UTF_8), 422);
		assertThat(notDocx.get("detail").asString()).doesNotContain("esto no es");

		String xxe = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY secret SYSTEM \"file:///etc/hostname\">]><w:document " + NS
				+ "><w:body><w:p><w:r><w:t>&secret;</w:t></w:r></w:p></w:body></w:document>";
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
			zip.write("<Types/>".getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
			zip.putNextEntry(new ZipEntry("word/document.xml"));
			zip.write(xxe.getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		JsonNode rejected = upload(client, "SYNTH_BAD2", out.toByteArray(), 422);
		assertThat(rejected.toString()).doesNotContain("etc/hostname").doesNotContain("secret");
		assertThat(jdbc.sql("SELECT details->>'reason' FROM audit_event WHERE event_type = 'TEMPLATE_UPLOAD_REJECTED' ORDER BY id")
				.query(String.class).list()).contains("FORBIDDEN_XML_CONSTRUCT");
		assertThat(jdbc.sql("SELECT count(*) FROM document_template WHERE code IN ('SYNTH_BAD1', 'SYNTH_BAD2')").query(Long.class).single())
				.isZero();
		// The same code cannot be created twice.
		upload(client, "SYNTH_DUP", syntheticDocx(""), 201);
		upload(client, "SYNTH_DUP", syntheticDocx(""), 409);
	}

	@Test
	void auditTrailNeverContainsTemplateWording() throws Exception {
		ApiClient client = dentist();
		upload(client, "SYNTH_AUDIT", syntheticDocx(""), 201);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE event_type LIKE 'TEMPLATE_%'")
				.query(String.class).single();
		assertThat(details).contains("originalSha256").doesNotContain("Nombre del paciente")
				.doesNotContain("Etiqueta inventada").doesNotContain("Firma del paciente");
	}
}
