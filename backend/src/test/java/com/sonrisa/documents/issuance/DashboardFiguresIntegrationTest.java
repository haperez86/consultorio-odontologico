package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;

/** Panel figures of documents, treatments and balances, and who may see each. Synthetic data only. */
// Own schema: the figures are clinic-wide totals.
@TestPropertySource(properties = "sonrisa.test.isolated-schema=DashboardFigures")
class DashboardFiguresIntegrationTest extends DocumentTestSupport {

	@Test
	void countsPendingDocumentsActiveTreatmentsAndBalancesAccordingToPermissions() throws Exception {
		Actor dentist = actor("DENTIST");
		JsonNode empty = panel(dentist);
		assertThat(empty.get("documentsAwaitingSignature").asLong()).isZero();
		assertThat(empty.get("activeTreatments").asLong()).isZero();

		UUID patient = patient(LocalDate.now().minusYears(30));
		String template = approvedTemplate(dentist, "PANEL", FIELDS_BASIC, SIGNERS_PATIENT_ONLY, "DIENTE");
		issued(dentist, patient, template, participants(patientParticipant()));
		String record = "/api/patients/" + patient + "/clinical-record";
		dentist.client().post(record, "{}").andExpect(status().is2xxSuccessful());
		jdbc.sql("""
				INSERT INTO treatment_plan (id, record_id, title, status, created_by)
				SELECT gen_random_uuid(), id, 'Plan sintetico', 'EN_CURSO', :u FROM clinical_record WHERE patient_id = :p""")
				.param("u", dentist.id()).param("p", patient).update();
		dentist.client().post("/api/finance/orders", "{\"patientId\":\"" + patient
				+ "\",\"description\":\"Trabajo sintetico\",\"idempotencyKey\":\"panel-order\",\"items\":"
				+ "[{\"description\":\"Item\",\"quantity\":1,\"unitAmount\":\"150000\",\"reason\":\"Motivo\"}]}")
				.andExpect(status().isCreated());

		JsonNode full = panel(dentist);
		assertThat(full.get("documentsAwaitingSignature").asLong()).isEqualTo(1);
		assertThat(full.get("activeTreatments").asLong()).isEqualTo(1);
		assertThat(full.get("outstandingBalance").asString()).startsWith("150000");

		assertThat(panel(actor("ADMIN")).get("outstandingBalance").asString()).startsWith("150000");

		// The assistant works with one patient's account, but never sees the figure of the whole clinic.
		Actor helper = actor("ASSISTANT");
		JsonNode assistant = panel(helper);
		assertThat(assistant.get("outstandingBalance").isNull()).isTrue();
		helper.client().get("/api/finance/orders").andExpect(status().isForbidden());
		helper.client().get("/api/finance/reports/receivables").andExpect(status().isForbidden());
		helper.client().get("/api/finance/orders?patientId=" + patient).andExpect(status().isOk());
		helper.client().get("/api/finance/patients/" + patient + "/account").andExpect(status().isOk());
		dentist.client().get("/api/finance/orders").andExpect(status().isOk());
		assertThat(assistant.get("documentsAwaitingSignature").isNull()).isTrue();
		assertThat(assistant.get("activeTreatments").isNull()).isTrue();
	}

	private JsonNode panel(Actor who) throws Exception {
		return JSON.readTree(who.client().get("/api/dashboard").andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8));
	}
}
