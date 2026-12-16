package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Laboratory payments stay consultable after a void (S6): the list of a laboratory shows ALL its payments with their status, void reason,
 * author and date, allocations and unapplied money; the detail carries the same; a void keeps the original, reverses the cash once and
 * recalculates the laboratory balance; a second void is a 409. Synthetic data only.
 */
class LabPaymentHistoryTest extends ExpenseLabTestSupport {

	@Test
	void aVoidedPaymentRemainsListedWithItsStatusReasonAuthorAndAllocations() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID laboratory = laboratory(dentist);
		UUID other = laboratory(dentist);
		UUID method = method(dentist, false);
		String job = labOrder(dentist, order(dentist, patient(), "900"), laboratory, "300").get("id").asString();
		JsonNode kept = labPayment(dentist, laboratory, "100", method, labAlloc(job, "100"));
		JsonNode voided = labPayment(dentist, laboratory, "150", method, labAlloc(job, "120"));
		labPayment(dentist, other, "40", method, "");
		assertThat(labBalance(dentist, laboratory).get("outstanding").asString()).isEqualTo("80");
		assertThat(labBalance(dentist, laboratory).get("unappliedPayments").asString()).isEqualTo("30");

		String id = voided.get("id").asString();
		JsonNode afterVoid = json(dentist.client().post("/api/finance/lab-payments/" + id + "/void", "{\"reason\":\"Pago duplicado sintetico\"}")
				.andExpect(status().isOk()));
		assertThat(afterVoid.get("status").asString()).isEqualTo("VOIDED");
		assertThat(afterVoid.get("voided").get("reason").asString()).isEqualTo("Pago duplicado sintetico");
		assertThat(afterVoid.get("voided").get("actorName").asString()).isNotBlank();
		assertThat(afterVoid.get("voided").get("at").asString()).isNotBlank();

		// list of the laboratory: both payments, none of the other laboratory
		JsonNode all = json(dentist.client().get("/api/finance/lab-payments?laboratoryId=" + laboratory + "&includeVoided=true").andExpect(status().isOk()));
		assertThat(all).hasSize(2);
		JsonNode listed = null;
		for (JsonNode p : all) {
			assertThat(p.get("laboratoryId").asString()).isEqualTo(laboratory.toString());
			if (p.get("id").asString().equals(id)) {
				listed = p;
			}
		}
		assertThat(listed).isNotNull();
		assertThat(listed.get("status").asString()).isEqualTo("VOIDED");
		assertThat(listed.get("amount").asString()).isEqualTo("150");
		assertThat(listed.get("voided").get("reason").asString()).isEqualTo("Pago duplicado sintetico");
		assertThat(listed.get("allocations")).hasSize(1);
		assertThat(listed.get("allocations").get(0).get("labOrderId").asString()).isEqualTo(job);
		assertThat(listed.get("allocations").get(0).get("amount").asString()).isEqualTo("120");
		assertThat(listed.get("unapplied").asString()).isEqualTo("0");
		// the payment that was not voided keeps its status
		for (JsonNode p : all) {
			if (p.get("id").asString().equals(kept.get("id").asString())) {
				assertThat(p.get("status").asString()).isEqualTo("ACTIVE");
				assertThat(p.get("voided").isNull()).isTrue();
			}
		}

		// without the voided ones, only on request
		JsonNode active = json(dentist.client().get("/api/finance/lab-payments?laboratoryId=" + laboratory + "&includeVoided=false").andExpect(status().isOk()));
		assertThat(active).hasSize(1);
		assertThat(active.get(0).get("status").asString()).isEqualTo("ACTIVE");
		assertThat(json(dentist.client().get("/api/finance/lab-payments?laboratoryId=" + laboratory))).hasSize(2);

		// detail
		JsonNode detail = json(dentist.client().get("/api/finance/lab-payments/" + id).andExpect(status().isOk()));
		assertThat(detail.get("status").asString()).isEqualTo("VOIDED");
		assertThat(detail.get("voided").get("reason").asString()).isEqualTo("Pago duplicado sintetico");
		assertThat(detail.get("allocations")).hasSize(1);

		// the original row is untouched, the cash is reversed exactly once, the balance is recalculated
		assertThat(count("SELECT count(*) FROM lab_payment WHERE id = '" + id + "' AND amount = 150")).isEqualTo(1);
		assertThat(cash("LAB_PAYMENT", id)).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM cash_movement WHERE origin_type = 'LAB_PAYMENT_VOID' AND direction = 'IN' AND origin_id IN "
				+ "(SELECT id FROM lab_payment_void WHERE lab_payment_id = '" + id + "')")).isEqualTo(1);
		JsonNode balance = labBalance(dentist, laboratory);
		assertThat(balance.get("paid").asString()).isEqualTo("100");
		assertThat(balance.get("outstanding").asString()).isEqualTo("200");
		assertThat(balance.get("unappliedPayments").asString()).isEqualTo("0");

		// a second void is rejected and changes nothing
		dentist.client().post("/api/finance/lab-payments/" + id + "/void", "{\"reason\":\"Otra vez\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ALREADY_VOIDED"));
		assertThat(count("SELECT count(*) FROM lab_payment_void WHERE lab_payment_id = '" + id + "'")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM cash_movement WHERE origin_type = 'LAB_PAYMENT_VOID' AND origin_id IN "
				+ "(SELECT id FROM lab_payment_void WHERE lab_payment_id = '" + id + "')")).isEqualTo(1);
	}

	@Test
	void theListAndTheVoidAreProtectedByTheirOwnPermissions() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		JsonNode payment = labPayment(dentist, laboratory, "10", method, "");
		assistant.client().get("/api/finance/lab-payments?laboratoryId=" + laboratory + "&includeVoided=true").andExpect(status().isForbidden());
		assistant.client().get("/api/finance/lab-payments/" + payment.get("id").asString()).andExpect(status().isForbidden());
		assistant.client().post("/api/finance/lab-payments/" + payment.get("id").asString() + "/void", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
		client().get("/api/finance/lab-payments").andExpect(status().isUnauthorized());
	}
}
