package com.sonrisa.documents.issuance;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.templates.TemplateApiIntegrationTest;
import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Shared fixtures for the issuance and signing tests. Everything is synthetic. */
abstract class DocumentTestSupport extends AbstractIntegrationTest {

	static final JsonMapper JSON = JsonMapper.builder().build();

	record Actor(ApiClient client, UUID id, String email) {
	}

	Actor actor(String... roles) throws Exception {
		String email = createUser(roles);
		return new Actor(loggedIn(email), users.findByEmail(email).orElseThrow().id(), email);
	}

	static final String FIELDS_BASIC = """
			{"fields":[
			 {"key":"patient_name","label":"Nombre","type":"TEXT","required":true,"source":"PATIENT"},
			 {"key":"observations","label":"Observaciones","type":"TEXT","required":true,"source":"MANUAL"},
			 {"key":"anesthesia_choice","label":"Anestesia","type":"SINGLE_CHOICE","required":false,"source":"MANUAL","options":["LOCAL","NINGUNA"]},
			 {"key":"procedure_date","label":"Fecha del procedimiento","type":"DATE","required":false,"source":"MANUAL"},
			 {"key":"authorize_photos","label":"Fotografias","type":"DECISION","required":false,"source":"MANUAL"}
			]}""";

	static final String SIGNERS_PATIENT_DENTIST = """
			{"signers":[{"role":"PATIENT","required":true},{"role":"DENTIST","required":true}]}""";
	static final String SIGNERS_PATIENT_ONLY = """
			{"signers":[{"role":"PATIENT","required":true}]}""";
	static final String SIGNERS_WITH_OPTIONAL_WITNESS = """
			{"signers":[{"role":"PATIENT","required":true},{"role":"WITNESS","required":false}]}""";

	/** Uploads a synthetic DOCX and takes it through review to CURRENT; returns the template id. */
	String approvedTemplate(Actor dentist, String code, String fieldsJson, String signersJson, String target) throws Exception {
		JsonNode created = upload(dentist, code, TemplateApiIntegrationTest.syntheticDocx(signaturePlaces(signersJson), target));
		String base = "/api/document-templates/" + created.get("templateId").asString() + "/versions/"
				+ created.get("version").get("id").asString();
		dentist.client().put(base + "/fields", fieldsJson).andExpect(status().isOk());
		dentist.client().put(base + "/signers", signersJson).andExpect(status().isOk());
		dentist.client().post(base + "/submit", null).andExpect(status().isOk());
		dentist.client().post(base + "/approve", "{\"signersConfirmed\":true}").andExpect(status().isOk());
		return created.get("templateId").asString();
	}

	/** A signature place for every extra signer the template defines, so each one has an area of their own. */
	static String signaturePlaces(String signersJson) {
		return (signersJson.contains("DENTIST") ? TemplateApiIntegrationTest.signatureBox("Firma del odontólogo tratante") : "")
				+ (signersJson.contains("WITNESS") ? TemplateApiIntegrationTest.signatureBox("Firma del testigo") : "");
	}

	JsonNode upload(Actor dentist, String code, byte[] docx) throws Exception {
		MockMultipartFile file = new MockMultipartFile("file", "plantilla.docx", "application/octet-stream", docx);
		MvcResult result = dentist.client().send(MockMvcRequestBuilders.multipart("/api/document-templates").file(file)
				.param("code", code).param("name", "Plantilla sintetica " + code).param("docClass", "PROCEDURE_CONSENT"))
				.andExpect(status().isCreated()).andReturn();
		return JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	UUID patient(LocalDate birth) {
		UUID id = UUID.randomUUID();
		UUID owner = users.findByEmail(createUser("ADMIN")).orElseThrow().id();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name,
				                     name_key, search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', :b, '3000000000', :u)
				""").param("id", id).param("n", "D" + id.toString().substring(0, 8)).param("b", birth).param("u", owner).update();
		return id;
	}

	UUID representative(UUID patient) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient_representative (id, patient_id, full_name, document_type, document_number, relationship, phone, valid_from)
				VALUES (:id, :p, 'Representante Sintetico', 'CC', :n, 'Madre', '3000000001', CURRENT_DATE - 30)
				""").param("id", id).param("p", patient).param("n", "R" + id.toString().substring(0, 8)).update();
		return id;
	}

	static String participants(String... entries) {
		return "[" + String.join(",", entries) + "]";
	}

	static String patientParticipant() {
		return "{\"role\":\"PATIENT\"}";
	}

	static String dentistParticipant(UUID userId) {
		return "{\"role\":\"DENTIST\",\"userId\":\"" + userId + "\"}";
	}

	static String witnessParticipant() {
		return "{\"role\":\"WITNESS\",\"fullName\":\"Testigo Sintetico\"}";
	}

	JsonNode createDocument(Actor dentist, UUID patient, String templateId, String participantsJson, int expected) throws Exception {
		String body = "{\"patientId\":\"" + patient + "\",\"templateId\":\"" + templateId + "\",\"participants\":" + participantsJson + "}";
		String response = dentist.client().post("/api/patient-documents", body).andExpect(status().is(expected)).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
		return JSON.readTree(response);
	}

	static final String CHECKLIST_KEYS = "PATIENT_IDENTITY,DOCUMENT_MATCHES_PROCEDURE,PERSONAL_DATA,CLINICAL_DATA,CLINICAL_SELECTIONS,"
			+ "LEGAL_REPRESENTATIVE,PROFESSIONAL_IDENTITY,PARTICIPANTS,SIGNATURE_AREAS,DOCUMENT_COMPLETE,TEMPLATE_VERSION,PDF_REVIEWED";

	/** The twelve explicit confirmations of the dentist, all true except the ones named in {@code unchecked}. */
	static String checklist(String... unchecked) {
		java.util.Set<String> off = java.util.Set.of(unchecked);
		StringBuilder sb = new StringBuilder("{\"checklist\":{");
		for (String key : CHECKLIST_KEYS.split(",")) {
			sb.append(sb.charAt(sb.length() - 1) == '{' ? "" : ",").append('"').append(key).append("\":").append(!off.contains(key));
		}
		return sb.append("}}").toString();
	}

	/** The responsible dentist approves the issued document for signing (V22); expects success. */
	void approve(Actor dentist, String documentId) throws Exception {
		dentist.client().post("/api/patient-documents/" + documentId + "/approval/approve", checklist()).andExpect(status().isOk());
	}

	JsonNode approval(Actor who, String documentId) throws Exception {
		return JSON.readTree(who.client().get("/api/patient-documents/" + documentId + "/approval").andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	/** Creates, fills, issues and (V22) approves a document for signing; returns its view after issuing. */
	JsonNode issued(Actor dentist, UUID patient, String templateId, String participantsJson) throws Exception {
		JsonNode doc = issuedPendingReview(dentist, patient, templateId, participantsJson);
		approve(dentist, doc.get("id").asString());
		return doc;
	}

	/** Issued but not yet reviewed by the dentist: signing is blocked until {@link #approve}. */
	JsonNode issuedPendingReview(Actor dentist, UUID patient, String templateId, String participantsJson) throws Exception {
		JsonNode doc = createDocument(dentist, patient, templateId, participantsJson, 201);
		String id = doc.get("id").asString();
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"observations\":\"Texto sintetico\"}}")
				.andExpect(status().isOk());
		String response = dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		return JSON.readTree(response);
	}

	static String participantId(JsonNode doc, String role) {
		for (JsonNode p : doc.get("participants")) {
			if (p.get("role").asString().equals(role)) {
				return p.get("id").asString();
			}
		}
		throw new AssertionError("no participant " + role);
	}

	static String signBody(boolean identityChecked, String strokeBase64, String decisionsJson) {
		return "{\"identityChecked\":" + identityChecked + ",\"readComplete\":true,\"acceptedStatements\":[\"READ_COMPLETE\",\"EXPRESS_ACCEPTANCE\"],"
				+ (strokeBase64 == null ? "" : "\"strokePng\":\"" + strokeBase64 + "\",")
				+ "\"decisions\":" + (decisionsJson == null ? "[]" : decisionsJson) + "}";
	}

	static final String AUTHORIZE_PHOTOS = "[{\"key\":\"authorize_photos\",\"decision\":\"AUTHORIZE\"}]";

	/** A tiny valid PNG, base64 encoded. */
	static String stroke() throws Exception {
		BufferedImage image = new BufferedImage(40, 16, BufferedImage.TYPE_INT_ARGB);
		for (int x = 2; x < 38; x++) {
			image.setRGB(x, 8, 0xFF000000);
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(image, "png", out);
		return Base64.getEncoder().encodeToString(out.toByteArray());
	}

	/** A valid PNG with nothing drawn on it: fully transparent, like an untouched signature pad. */
	static String blankStroke() throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(40, 16, BufferedImage.TYPE_INT_ARGB), "png", out);
		return Base64.getEncoder().encodeToString(out.toByteArray());
	}

	List<String> statuses(UUID documentId) {
		return jdbc.sql("SELECT status FROM patient_document WHERE id = :id").param("id", documentId).query(String.class).list();
	}

	String statusOf(String documentId) {
		return jdbc.sql("SELECT status FROM patient_document WHERE id = CAST(:id AS uuid)").param("id", documentId).query(String.class).single();
	}
}
