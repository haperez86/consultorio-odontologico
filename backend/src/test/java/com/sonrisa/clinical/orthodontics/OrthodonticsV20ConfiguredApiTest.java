package com.sonrisa.clinical.orthodontics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;

/**
 * The clinical choices are configuration pending clinical ratification. These invented, synthetic values only prove that the
 * rules obey the configuration; they are not clinical classifications, scopes or lengths.
 */
@TestPropertySource(properties = { "sonrisa.orthodontics.class-options=CLASE_PRUEBA_1,CLASE_PRUEBA_2",
		"sonrisa.orthodontics.scope-options=ALCANCE_PRUEBA_A,ALCANCE_PRUEBA_B", "sonrisa.orthodontics.min-justification-chars=10",
		"sonrisa.orthodontics.min-printed-chars=5", "sonrisa.orthodontics.printed-max-chars=20" })
class OrthodonticsV20ConfiguredApiTest extends OrthodonticsTestSupport {

	@Test
	void theConfigurationIsExposedToTheInterface() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		JsonNode config = state(d, patient).get("config");
		assertThat(config.get("classOptions")).extracting(JsonNode::asString).containsExactly("CLASE_PRUEBA_1", "CLASE_PRUEBA_2");
		assertThat(config.get("scopeOptions")).extracting(JsonNode::asString).containsExactly("ALCANCE_PRUEBA_A", "ALCANCE_PRUEBA_B");
		assertThat(config.get("minJustificationChars").asInt()).isEqualTo(10);
		assertThat(config.get("minPrintedChars").asInt()).isEqualTo(5);
		assertThat(config.get("printedMaxChars").asInt()).isEqualTo(20);
	}

	@Test
	void aClassMustBeOneOfTheConfiguredOptionsWhenTheListIsDefined() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		for (String key : new String[] { "skeletal_class", "molar_class" }) {
			put(d, patient, key, text(0, "Texto libre")).andExpect(status().isUnprocessableEntity());
			put(d, patient, key, text(0, "clase_prueba_1")).andExpect(status().isUnprocessableEntity());
			put(d, patient, key, text(0, "CLASE_PRUEBA_2")).andExpect(status().isOk());
		}
		// the free text fields are not affected by the list of classes
		put(d, patient, "orthodontic_diagnosis", text(0, "Texto libre sintetico")).andExpect(status().isOk());
	}

	@Test
	void aGeneralizedScopeMustBeOneOfTheConfiguredScopes() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		put(d, patient, "involved_teeth", "{\"expectedVersionNo\":0,\"valueKind\":\"SCOPE_GENERALIZED\",\"scopeCode\":\"OTRO\"}")
				.andExpect(status().isUnprocessableEntity());
		put(d, patient, "involved_teeth", "{\"expectedVersionNo\":0,\"valueKind\":\"SCOPE_GENERALIZED\"}").andExpect(status().isUnprocessableEntity());
		put(d, patient, "involved_teeth", "{\"expectedVersionNo\":0,\"valueKind\":\"SCOPE_GENERALIZED\",\"scopeCode\":\"ALCANCE_PRUEBA_A\",\"teeth\":[11]}")
				.andExpect(status().isUnprocessableEntity());
		JsonNode ok = json(put(d, patient, "involved_teeth", "{\"expectedVersionNo\":0,\"valueKind\":\"SCOPE_GENERALIZED\",\"scopeCode\":\"ALCANCE_PRUEBA_B\"}")
				.andExpect(status().isOk()));
		assertThat(ok.get("current").get("scopeCode").asString()).isEqualTo("ALCANCE_PRUEBA_B");
		assertThat(ok.get("current").get("teeth").isNull()).isTrue();
		confirm(d, patient, "involved_teeth", 1).andExpect(status().isOk());
		// pieces after the scope: a new pending version
		JsonNode back = json(put(d, patient, "involved_teeth", teeth(1, "[11]")).andExpect(status().isOk()));
		assertThat(back.get("status").asString()).isEqualTo("ENTERED");
	}

	@Test
	void theMinimumAndMaximumLengthsFollowTheConfiguration() throws Exception {
		Dentist d = dentist();
		UUID patient = patientWithRecord(d);
		put(d, patient, "skeletal_class", notApplicable(0, "corta", "Breve ok")).andExpect(status().isUnprocessableEntity());
		put(d, patient, "skeletal_class", notApplicable(0, "Completa suficiente", "abc")).andExpect(status().isUnprocessableEntity());
		put(d, patient, "skeletal_class", notApplicable(0, "Completa suficiente", "x".repeat(21))).andExpect(status().isUnprocessableEntity());
		put(d, patient, "skeletal_class", notApplicable(0, "Completa suficiente", "x".repeat(20))).andExpect(status().isOk());
	}
}
