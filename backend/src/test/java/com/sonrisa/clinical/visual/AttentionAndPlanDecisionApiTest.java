package com.sonrisa.clinical.visual;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** R5.4-C: what an attention records, and the patient's decision on a proposed plan. */
class AttentionAndPlanDecisionApiTest extends VisualTestSupport {

	private JsonNode plan(Scenario s) throws Exception {
		return body(s.dentist().client().post(s.base() + "/treatment-plans", toJson(map("title", "Plan de prueba",
				"justification", "Justificación sintética",
				"items", List.of(map("description", "Procedimiento de prueba", "anatomicalArea", "Arcada superior")))))
				.andExpect(status().isCreated()));
	}

	@Test
	void theAttentionKeepsEveryClinicalFieldAndStaysFrozenOnceClosed() throws Exception {
		Scenario s = scenario();
		String url = s.base() + "/encounters/" + s.encounterId();
		String edit = toJson(map("reason", "Control", "findings", "Hallazgo sintético", "assessment", "Valoración sintética",
				"prognosis", "Pronóstico sintético", "supplies", "Material sintético", "incidents", "Ninguno",
				"patientResponse", "Respuesta sintética", "version", 1));
		s.dentist().client().put(url, edit).andExpect(status().isOk())
				.andExpect(jsonPath("$.assessment").value("Valoración sintética"))
				.andExpect(jsonPath("$.prognosis").value("Pronóstico sintético"))
				.andExpect(jsonPath("$.supplies").value("Material sintético"))
				.andExpect(jsonPath("$.incidents").value("Ninguno"))
				.andExpect(jsonPath("$.patientResponse").value("Respuesta sintética"));
		s.dentist().client().post(url + "/procedures",
				toJson(map("description", "Procedimiento", "anatomicalArea", "Cuadrante 1")))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.anatomicalArea").value("Cuadrante 1"));
		closeEncounter(s.encounterId(), s.dentist().id());
		s.dentist().client().put(url, edit).andExpect(status().isConflict());
	}

	@Test
	void acceptingAProposedPlanRecordsWhoAndWhenWithoutChangingItsStatus() throws Exception {
		Scenario s = scenario();
		JsonNode plan = plan(s);
		assertThat(plan.get("justification").asString()).isEqualTo("Justificación sintética");
		assertThat(plan.get("acceptedAt").isNull()).isTrue();
		assertThat(plan.get("items").get(0).get("anatomicalArea").asString()).isEqualTo("Arcada superior");
		String url = s.base() + "/treatment-plans/" + plan.get("id").asString() + "/decision";

		JsonNode accepted = body(s.dentist().client().post(url, "{\"accepted\":true}").andExpect(status().isOk()));
		assertThat(accepted.get("status").asString()).isEqualTo("PROPUESTO");
		assertThat(accepted.get("acceptedAt").isNull()).isFalse();
		assertThat(accepted.get("acceptedBy").get("id").asString()).isEqualTo(s.dentist().id().toString());
		assertThat(accepted.get("items").get(0).get("status").asString()).isEqualTo("PENDIENTE");
		assertThat(accepted.toString()).contains("PLAN_ACCEPTED");
		s.dentist().client().post(url, "{\"accepted\":true}").andExpect(status().isConflict());
		s.dentist().client().post(url, "{\"accepted\":false,\"reason\":\"Otra cosa\"}").andExpect(status().isConflict());
	}

	@Test
	void rejectingAProposedPlanCancelsItWithTheReason() throws Exception {
		Scenario s = scenario();
		String url = s.base() + "/treatment-plans/" + plan(s).get("id").asString() + "/decision";

		JsonNode rejected = body(s.dentist().client().post(url, "{\"accepted\":false,\"reason\":\"No desea el tratamiento\"}")
				.andExpect(status().isOk()));
		assertThat(rejected.get("status").asString()).isEqualTo("CANCELADO");
		assertThat(rejected.toString()).contains("PLAN_REJECTED", "No desea el tratamiento");
		assistant().post(url, "{\"accepted\":true}").andExpect(status().isForbidden());
	}
}
