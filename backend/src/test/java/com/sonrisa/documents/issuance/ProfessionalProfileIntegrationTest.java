package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.sonrisa.documents.professional.ProfessionalLookup;
import com.sonrisa.documents.professional.ProfessionalLookup.Status;
import com.sonrisa.documents.professional.ProfessionalProfileResolver;
import com.sonrisa.support.SyntheticProfessionalConfig;

import tools.jackson.databind.JsonNode;

/** The professional identity comes only from the verified profile; without it nothing is issued. Synthetic data only. */
class ProfessionalProfileIntegrationTest extends DocumentTestSupport {

	static final String FIELDS_WITH_PROFESSIONAL = """
			{"fields":[
			 {"key":"patient_name","label":"Nombre","type":"TEXT","required":true,"source":"PATIENT"},
			 {"key":"patient_age","label":"Edad","type":"TEXT","required":false,"source":"PATIENT"},
			 {"key":"patient_phone","label":"Telefono","type":"TEXT","required":false,"source":"PATIENT"},
			 {"key":"dentist_name","label":"Odontologo","type":"TEXT","required":true,"source":"PROFESSIONAL"},
			 {"key":"dentist_license","label":"Registro profesional","type":"TEXT","required":true,"source":"PROFESSIONAL"},
			 {"key":"tooth","label":"Diente","type":"TEXT","required":true,"source":"CLINICAL_RECORD"}
			]}""";

	@Autowired
	ProfessionalProfileResolver resolver;

	@AfterEach
	void reset() {
		SyntheticProfessionalConfig.reset();
	}

	@Test
	void professionalFieldsComeFromTheVerifiedProfileNeverFromTheAccount() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "PRO_OK", FIELDS_WITH_PROFESSIONAL, SIGNERS_PATIENT_DENTIST, "DIENTE");
		// Away from the birthday: the age follows the clinic's day, which can trail the JVM's UTC day.
		UUID patient = patient(LocalDate.now().minusYears(30).minusMonths(1));
		ProfessionalLookup profile = resolver.lookup(dentist.id());

		JsonNode draft = createDocument(dentist, patient, template, participants(patientParticipant(), dentistParticipant(dentist.id())), 201);
		JsonNode values = draft.get("fieldValues");
		assertThat(values.get("dentist_name").asString()).isEqualTo(profile.professional().fullName());
		assertThat(values.get("dentist_license").asString()).isEqualTo(profile.professional().licenseNumber());
		assertThat(values.get("dentist_name").asString()).isNotEqualTo("Usuario de prueba"); // not the account display name
		assertThat(values.get("patient_age").asString()).isEqualTo("30");
		assertThat(values.get("patient_phone").asString()).isEqualTo("3000000000");
		// Clinical values are never filled automatically.
		assertThat(values.has("tooth")).isFalse();
		// The signer's printed name is the official one.
		boolean official = false;
		for (JsonNode p : draft.get("participants")) {
			if ("DENTIST".equals(p.get("role").asString())) {
				official = p.get("fullName").asString().equals(profile.professional().fullName());
			}
		}
		assertThat(official).isTrue();
	}

	@Test
	void withoutAVerifiedProfileTheDocumentCannotBeStartedOrIssued() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "PRO_BLOCK", FIELDS_WITH_PROFESSIONAL, SIGNERS_PATIENT_DENTIST, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(30));
		String parts = participants(patientParticipant(), dentistParticipant(dentist.id()));

		for (Status blocked : new Status[] { Status.NOT_LINKED, Status.PROFILE_INCOMPLETE, Status.INACTIVE, Status.LINK_MODEL_UNAVAILABLE }) {
			SyntheticProfessionalConfig.block(dentist.id(), blocked);
			JsonNode problem = createDocument(dentist, patient, template, parts, 422);
			assertThat(problem.get("detail").asString()).contains("perfil profesional");
		}

		// A draft created while verified cannot be issued once the profile stops being verifiable.
		SyntheticProfessionalConfig.reset();
		JsonNode draft = createDocument(dentist, patient, template, parts, 201);
		String id = draft.get("id").asString();
		dentist.client().put("/api/patient-documents/" + id + "/fields", "{\"values\":{\"tooth\":\"16\"}}").andExpect(status().isOk());
		SyntheticProfessionalConfig.block(dentist.id(), Status.NOT_LINKED);
		dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("asociar")));
		SyntheticProfessionalConfig.reset();
		dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().isOk());
	}

	@Test
	void professionalCannotBeTypedInByHandNorInferredFromTheAccount() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "PRO_MANUAL", FIELDS_WITH_PROFESSIONAL, SIGNERS_PATIENT_DENTIST, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(30));
		SyntheticProfessionalConfig.block(dentist.id(), Status.LINK_MODEL_UNAVAILABLE);
		// Supplying the values in the request does not replace the missing profile.
		String body = "{\"patientId\":\"" + patient + "\",\"templateId\":\"" + template + "\",\"participants\":"
				+ participants(patientParticipant(), dentistParticipant(dentist.id()))
				+ ",\"fieldValues\":{\"dentist_name\":\"Dr. Escrito A Mano\",\"dentist_license\":\"RP-000\"}}";
		dentist.client().post("/api/patient-documents", body).andExpect(status().isUnprocessableEntity());
		assertThat(jdbc.sql("SELECT count(*) FROM patient_document WHERE patient_id = :p").param("p", patient).query(Long.class).single()).isZero();

		// Even with a verified profile, professional fields are not editable by hand.
		SyntheticProfessionalConfig.reset();
		JsonNode draft = createDocument(dentist, patient, template, participants(patientParticipant(), dentistParticipant(dentist.id())), 201);
		dentist.client().put("/api/patient-documents/" + draft.get("id").asString() + "/fields",
				"{\"values\":{\"dentist_name\":\"Dr. Escrito A Mano\"}}").andExpect(status().isBadRequest());
	}

	@Test
	void theScreenCanAskWhetherTheProfileIsVerified() throws Exception {
		Actor dentist = actor("DENTIST");
		dentist.client().get("/api/patient-documents/professional-status").andExpect(status().isOk())
				.andExpect(jsonPath("$.verified").value(true));
		SyntheticProfessionalConfig.block(dentist.id(), Status.NOT_LINKED);
		dentist.client().get("/api/patient-documents/professional-status").andExpect(status().isOk())
				.andExpect(jsonPath("$.verified").value(false)).andExpect(jsonPath("$.status").value("NOT_LINKED"))
				.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("asociar")));
	}

	@Test
	void lookupRulesAreCentralised() {
		UUID id = UUID.randomUUID();
		assertThat(ProfessionalLookup.fromLinkedProfile(id, false, "A", "1", null).status()).isEqualTo(Status.INACTIVE);
		assertThat(ProfessionalLookup.fromLinkedProfile(id, true, "A", " ", null).status()).isEqualTo(Status.PROFILE_INCOMPLETE);
		assertThat(ProfessionalLookup.fromLinkedProfile(id, true, " ", "1", null).status()).isEqualTo(Status.PROFILE_INCOMPLETE);
		assertThat(ProfessionalLookup.fromLinkedProfile(id, true, "A", "1", null).isVerified()).isTrue();
	}

	@Test
	void clinicalValuesAreOnlySuggestedFromTheRecordAndNeverWrittenByThemselves() throws Exception {
		Actor dentist = actor("DENTIST");
		String template = approvedTemplate(dentist, "PRO_CLIN", FIELDS_WITH_PROFESSIONAL, SIGNERS_PATIENT_DENTIST, "DIENTE");
		UUID patient = patient(LocalDate.now().minusYears(30));
		UUID record = UUID.randomUUID();
		UUID plan = UUID.randomUUID();
		UUID item = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:r, :p, :u)").param("r", record).param("p", patient)
				.param("u", dentist.id()).update();
		jdbc.sql("INSERT INTO treatment_plan (id, record_id, title, created_by) VALUES (:id, :r, 'Plan sintetico', :u)").param("id", plan)
				.param("r", record).param("u", dentist.id()).update();
		jdbc.sql("INSERT INTO treatment_item (id, plan_id, record_id, seq, description, tooth_code) VALUES (:id, :pl, :r, 1, 'Item sintetico', 16)")
				.param("id", item).param("pl", plan).param("r", record).update();

		String body = "{\"patientId\":\"" + patient + "\",\"templateId\":\"" + template + "\",\"treatmentItemId\":\"" + item
				+ "\",\"participants\":" + participants(patientParticipant(), dentistParticipant(dentist.id())) + "}";
		JsonNode draft = JSON.readTree(dentist.client().post("/api/patient-documents", body).andExpect(status().isCreated()).andReturn()
				.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
		assertThat(draft.get("fieldValues").has("tooth")).isFalse(); // not written by itself

		JsonNode suggestions = JSON.readTree(dentist.client().get("/api/patient-documents/" + draft.get("id").asString() + "/clinical-suggestions")
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
		assertThat(suggestions.size()).isEqualTo(1);
		assertThat(suggestions.get(0).get("key").asString()).isEqualTo("tooth");
		assertThat(suggestions.get(0).get("value").asString()).isEqualTo("16");
		assertThat(suggestions.get(0).get("needsConfirmation").asBoolean()).isTrue();
	}
}
