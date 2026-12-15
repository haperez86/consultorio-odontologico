package com.sonrisa.documents.issuance;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.sonrisa.documents.fidelity.FieldMapProvider;
import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.documents.overlay.FieldMapConfig.FieldSpec;
import com.sonrisa.documents.overlay.FieldMapConfig.Participant;
import com.sonrisa.documents.overlay.FieldMapConfig.Source;
import com.sonrisa.documents.overlay.SyntheticFormPdf;
import com.sonrisa.support.SyntheticFidelityConfig;

import tools.jackson.databind.JsonNode;

/**
 * Fixtures of the V20 issuance tests: a SYNTHETIC format whose map declares the five orthodontic data (on the blanks of the
 * invented one-page form), and the calls to enter and confirm them. The real ORTODONCIA format is not touched here.
 */
abstract class OrthodonticsV20Support extends DocumentTestSupport {

	static final String ORTHO_PREFIX = SyntheticFidelityConfig.PREFIX + "ORTHO";
	static final String[] KEYS = { "orthodontic_diagnosis", "skeletal_class", "molar_class", "involved_teeth", "estimated_treatment_time" };

	/** The issuing map of the synthetic form with the five clinical blanks in place of the patient ones. */
	static FieldMapConfig orthoConfig() {
		FieldMapConfig c = SyntheticFormPdf.issuanceConfig();
		Set<String> removed = Set.of("patient.name", "patient.document", "patient.phone", "professional.registry");
		List<FieldSpec> fields = new ArrayList<>(c.fields().stream().filter(f -> !removed.contains(f.key())).toList());
		fields.add(clinical("orthodontic_diagnosis", "Nombre completo:", "DATOS DEL PACIENTE"));
		fields.add(clinical("skeletal_class", "Documento de identidad:", "DATOS DEL PACIENTE"));
		fields.add(clinical("molar_class", "Teléfono:", "DATOS DEL PACIENTE")); // a short blank of underscores
		fields.add(clinical("involved_teeth", "Historia clínica N.°:", "DATOS DEL PACIENTE"));
		fields.add(clinical("estimated_treatment_time", "Registro profesional:", "ODONTÓLOGO TRATANTE"));
		return new FieldMapConfig(c.sections(), c.columns(), fields, c.signatures());
	}

	private static FieldSpec clinical(String key, String label, String section) {
		return new FieldSpec(key, label, section, null, 1, Participant.PATIENT, Source.CLINICAL_RECORD, true);
	}

	/** Serves the synthetic orthodontic map to the templates whose code starts with {@code FID_ORTHO}; everything else is unchanged. */
	@TestConfiguration
	static class OrthoMaps {

		@Bean
		static BeanPostProcessor orthoMapProvider() {
			return new BeanPostProcessor() {
				@Override
				public Object postProcessAfterInitialization(Object bean, String beanName) {
					if (bean instanceof FieldMapProvider delegate) {
						return (FieldMapProvider) code -> code != null && code.startsWith(ORTHO_PREFIX) ? Optional.of(orthoConfig())
								: delegate.forTemplate(code);
					}
					return bean;
				}
			};
		}
	}

	String orthoTemplate(Actor dentist) throws Exception {
		return approvedTemplate(dentist, ORTHO_PREFIX + "_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(),
				FidelityPdfIntegrationTest.FIELDS, FidelityPdfIntegrationTest.SIGNERS, "DIENTE");
	}

	String plainTemplate(Actor dentist) throws Exception {
		return approvedTemplate(dentist, SyntheticFidelityConfig.PREFIX + "PLAIN_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(),
				FidelityPdfIntegrationTest.FIELDS, FidelityPdfIntegrationTest.SIGNERS, "DIENTE");
	}

	UUID record(UUID patient, UUID openedBy) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", id).param("p", patient).param("u", openedBy).update();
		return id;
	}

	String participantsOf(Actor dentist) {
		return participants(patientParticipant(), dentistParticipant(dentist.id()));
	}

	static String base(UUID patient) {
		return "/api/patients/" + patient + "/clinical-record/orthodontics";
	}

	static String valueBody(String key, int expected, String text) {
		return "involved_teeth".equals(key) ? "{\"expectedVersionNo\":" + expected + ",\"valueKind\":\"VALUE\",\"teeth\":[11,21]}"
				: "{\"expectedVersionNo\":" + expected + ",\"valueKind\":\"VALUE\",\"valueText\":" + JSON.writeValueAsString(text) + "}";
	}

	static String naBody(int expected, String full, String printed) {
		return "{\"expectedVersionNo\":" + expected + ",\"valueKind\":\"NOT_APPLICABLE\",\"justification\":" + JSON.writeValueAsString(full)
				+ ",\"printedJustification\":" + JSON.writeValueAsString(printed) + "}";
	}

	int enter(Actor dentist, UUID patient, String key, String body) throws Exception {
		String response = dentist.client().put(base(patient) + "/" + key, body).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		return JSON.readTree(response).get("current").get("versionNo").asInt();
	}

	void confirm(Actor dentist, UUID patient, String key, int version) throws Exception {
		dentist.client().post(base(patient) + "/" + key + "/confirm", "{\"versionNo\":" + version + "}").andExpect(status().isOk());
	}

	/** Enters and confirms the five values: the skeletal class as "No aplica" with two independent texts when {@code skeletalNa}. */
	void fillAll(Actor dentist, UUID patient, boolean skeletalNa) throws Exception {
		for (String key : KEYS) {
			String body = "skeletal_class".equals(key) && skeletalNa ? naBody(0, "Justificacion completa sintetica NO IMPRIMIR", "Breve sintetica impresa")
					: valueBody(key, 0, "Texto sintetico de " + key);
			confirm(dentist, patient, key, enter(dentist, patient, key, body));
		}
	}

	String issueBody(Actor dentist, String id, int expected) throws Exception {
		return dentist.client().post("/api/patient-documents/" + id + "/issue", "{}").andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
	}

	JsonNode clinicalValues(Actor who, String id) throws Exception {
		return JSON.readTree(who.client().get("/api/patient-documents/" + id + "/clinical-values").andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}

	byte[] download(Actor who, String id, String file) throws Exception {
		MvcResult started = who.client().get("/api/patient-documents/" + id + "/pdf?file=" + file).andExpect(request().asyncStarted()).andReturn();
		return mvc.perform(MockMvcRequestBuilders.asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
	}

	static String text(byte[] pdf) throws Exception {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			return new PDFTextStripper().getText(doc);
		}
	}

	long snapshotRows(String documentId) {
		return jdbc.sql("SELECT count(*) FROM document_clinical_snapshot WHERE document_id = CAST(:d AS uuid)").param("d", documentId).query(Long.class).single();
	}
}
