package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * D4: the immutable order log (RF-098) learns that a lab job was associated, without cost or laboratory (CA-44, CA-54). D3: tariff
 * validation permissions (RF-086..RF-088, RF-127); self-validation by whoever holds finance:tariff:validate is the current, documented
 * behaviour (pending decision P-28). Synthetic data only.
 */
class OrderLogAndTariffSeparationTest extends ExpenseLabTestSupport {

	private static final String NOTE = "Trabajo de laboratorio asociado";

	private JsonNode orderOf(Actor who, UUID id) throws Exception {
		return json(who.client().get("/api/finance/orders/" + id).andExpect(status().isOk()));
	}

	private long notes(UUID order) {
		return count("SELECT count(*) FROM work_order_event WHERE order_id = '" + order + "' AND kind = 'NOTE'");
	}

	@Test
	void associatingALabJobLeavesAGenericNoteWithActorAndDateButNoCostOrLaboratory() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID order = order(dentist, patient(), "900");
		UUID laboratory = laboratory(dentist);
		labOrder(dentist, order, laboratory, "387654");
		JsonNode events = orderOf(dentist, order).get("events");
		JsonNode last = events.get(events.size() - 1);
		assertThat(last.get("kind").asString()).isEqualTo("NOTE");
		assertThat(last.get("reason").asString()).isEqualTo(NOTE);
		assertThat(last.get("actorName").asString()).isNotBlank();
		assertThat(last.get("at").isNull()).isFalse();
		assertThat(last.get("occurredAt").isNull()).isFalse();
		assertThat(notes(order)).isEqualTo(1);
		String seenByAssistant = assistant.client().get("/api/finance/orders/" + order).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String text = seenByAssistant.replace(NOTE, "");
		assertThat(text).doesNotContain("387654").doesNotContainIgnoringCase("laborator").doesNotContain(laboratory.toString());
		// changing the dates of the job writes nothing in the order
		String job = jdbc.sql("SELECT id FROM lab_order WHERE work_order_id = :o").param("o", order).query(UUID.class).single().toString();
		dentist.client().put("/api/finance/lab-orders/" + job + "/dates", "{\"requestedOn\":\"" + yesterday() + "\"}").andExpect(status().isOk());
		assertThat(notes(order)).isEqualTo(1);
	}

	@Test
	void aFailedAssociationLeavesNoEventAndACancelledOrderStillAcceptsTheNote() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID order = order(dentist, patient(), "900");
		UUID laboratory = laboratory(dentist);
		dentist.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + order + "\",\"workOrderItemId\":\"" + UUID.randomUUID()
				+ "\",\"laboratoryId\":\"" + laboratory + "\"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + order + "\",\"laboratoryId\":\"" + UUID.randomUUID() + "\"}")
				.andExpect(status().isNotFound());
		assertThat(notes(order)).isZero();
		// V22 only forbids UPDATE/DELETE on the log (append-only), so a NOTE is accepted even on a final order
		dentist.client().post("/api/finance/orders/" + order + "/cancel", "{\"reason\":\"Ya no lo requiere\"}").andExpect(status().isOk());
		labOrder(dentist, order, laboratory, null);
		assertThat(notes(order)).isEqualTo(1);
	}

	@Test
	void whoLacksTheValidatePermissionCannotValidateNorProposeValidated_andAPendingTariffIsNotUsable() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID service = service();
		String prices = "/api/services/" + service + "/prices";
		assistant.client().post(prices, tariffBody("FIXED", "100", null, "x", true)).andExpect(status().isForbidden());
		String pending = json(dentist.client().post(prices, tariffBody("FIXED", "100", null, "Carga", false))).get("id").asString();
		assistant.client().post(prices + "/" + pending + "/validate", "{}").andExpect(status().isForbidden());
		assertThat(count("SELECT count(*) FROM service_price WHERE service_id = '" + service + "' AND status = 'PENDIENTE_VALIDACION'")).isEqualTo(1);
		dentist.client().post("/api/finance/orders", orderBody(patient(), service, "100", null)).andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("TARIFF_NOT_VALIDATED"));
	}

	/** Current behaviour, not a decision: P-28 leaves open whether the proposer may validate their own tariff (see Log L19). */
	@Test
	void currentBehaviourWhoHoldsValidateMayValidateTheirOwnProposal() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = service();
		String prices = "/api/services/" + service + "/prices";
		dentist.client().post(prices, tariffBody("FIXED", "100", null, "Directa", true)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("VALIDADA"));
		String pending = json(dentist.client().post(prices, tariffBody("FIXED", "120", null, "Luego", false))).get("id").asString();
		dentist.client().post(prices + "/" + pending + "/validate", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VALIDADA"));
	}
}
