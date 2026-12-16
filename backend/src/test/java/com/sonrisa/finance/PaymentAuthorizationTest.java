package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Backend authorization of the payment endpoints (S12, RF-127, CA-54): the permission is checked on the server. By default (P-28, pending
 * ratification) ADMIN and DENTIST do everything and ASSISTANT only reads and registers payments; a missing session is 401, a missing
 * permission 403 and a patient, order or payment of someone else or unknown is 404. Synthetic data only.
 */
class PaymentAuthorizationTest extends PaymentTestSupport {

	@Test
	void anAssistantRegistersPaymentsAndReadsButNeverReversesReleasesRefundsOrAdministers() throws Exception {
		Actor admin = actor("ADMIN");
		Actor assistant = actor("ASSISTANT");
		UUID patient = patient();
		UUID order = order(admin, patient, "300");
		UUID method = method(admin, false);

		JsonNode payment = json(pay(assistant, patient, "100", method, alloc(order, "100"), "k-" + UUID.randomUUID(), null).andExpect(status().isCreated()));
		String id = payment.get("id").asString();
		String allocation = payment.get("allocations").get(0).get("id").asString();
		// reads
		assistant.client().get("/api/finance/payments/" + id).andExpect(status().isOk());
		assistant.client().get("/api/finance/payments/" + id + "/receipt").andExpect(status().isOk());
		assistant.client().get("/api/finance/patients/" + patient + "/account").andExpect(status().isOk());
		assistant.client().get("/api/finance/payment-methods").andExpect(status().isOk());
		// applies existing credit is a payment write
		assistant.client().post("/api/finance/payments/" + id + "/allocations", "{\"allocations\":[" + alloc(order, "10") + "]}")
				.andExpect(status().isConflict());
		// everything else is forbidden
		assistant.client().post("/api/finance/payments/" + id + "/reverse", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
		assistant.client().post("/api/finance/payments/" + id + "/allocations/" + allocation + "/release", "{\"reason\":\"x\"}")
				.andExpect(status().isForbidden());
		assistant.client().post("/api/finance/refunds", "{\"paymentId\":\"" + id + "\",\"amount\":\"1\",\"methodId\":\"" + method + "\",\"reason\":\"x\"}")
				.andExpect(status().isForbidden());
		assistant.client().post("/api/finance/payment-methods", "{\"code\":\"NUEVO\",\"label\":\"Nuevo\"}").andExpect(status().isForbidden());
		assistant.client().put("/api/finance/payment-methods/" + method, "{\"label\":\"Otro\",\"active\":false}").andExpect(status().isForbidden());
		assistant.client().get("/api/finance/verify-balances").andExpect(status().isForbidden());
		// nothing changed
		JsonNode after = json(admin.client().get("/api/finance/payments/" + id));
		assertThat(after.get("status").asString()).isEqualTo("ACTIVE");
		assertThat(after.get("applied").asString()).isEqualTo("100");
		assertThat(count("SELECT count(*) FROM refund WHERE payment_id = '" + id + "'")).isZero();
		assertThat(count("SELECT count(*) FROM payment_reversal WHERE payment_id = '" + id + "'")).isZero();
		assertThat(count("SELECT count(*) FROM payment_allocation_release WHERE allocation_id = '" + allocation + "'")).isZero();
	}

	@Test
	void adminAndDentistOperateEverything() throws Exception {
		for (String role : new String[] { "ADMIN", "DENTIST" }) {
			Actor actor = actor(role);
			UUID patient = patient();
			UUID order = order(actor, patient, "300");
			UUID method = method(actor, false);
			JsonNode payment = pay(actor, patient, "300", method, alloc(order, "300"));
			String id = payment.get("id").asString();
			actor.client().post("/api/finance/payments/" + id + "/allocations/" + payment.get("allocations").get(0).get("id").asString() + "/release",
					"{\"reason\":\"Liberar\"}").andExpect(status().isOk());
			actor.client().post("/api/finance/refunds", "{\"paymentId\":\"" + id + "\",\"amount\":\"100\",\"methodId\":\"" + method + "\",\"reason\":\"Devolver\"}")
					.andExpect(status().isCreated());
			actor.client().get("/api/finance/verify-balances?patientId=" + patient).andExpect(status().isOk());
			UUID second = patient();
			UUID secondOrder = order(actor, second, "100");
			JsonNode toReverse = pay(actor, second, "100", method, alloc(secondOrder, "100"));
			actor.client().post("/api/finance/payments/" + toReverse.get("id").asString() + "/reverse", "{\"reason\":\"Anular\"}")
					.andExpect(status().isOk());
		}
	}

	@Test
	void unknownOrForeignPatientsOrdersAndPaymentsAreNotFound() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID other = patient();
		UUID order = order(dentist, patient, "300");
		UUID otherOrder = order(dentist, other, "300");
		UUID method = method(dentist, false);
		dentist.client().get("/api/finance/patients/" + UUID.randomUUID() + "/account").andExpect(status().isNotFound());
		pay(dentist, UUID.randomUUID(), "10", method, alloc(order, "10"), "k-" + UUID.randomUUID(), null).andExpect(status().isNotFound());
		// an order of another patient cannot receive this patient's payment: reported as not found, nothing is written
		pay(dentist, patient, "10", method, alloc(otherOrder, "10"), "k-" + UUID.randomUUID(), null).andExpect(status().isNotFound());
		pay(dentist, patient, "10", method, alloc(UUID.randomUUID(), "10"), "k-" + UUID.randomUUID(), null).andExpect(status().isNotFound());
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id IN ('" + patient + "', '" + other + "')")).isZero();
		// the credit of a payment cannot be applied to an order of another patient either
		JsonNode payment = pay(dentist, patient, "100", method, alloc(order, "100"));
		dentist.client().post("/api/finance/payments/" + payment.get("id").asString() + "/allocations", "{\"allocations\":[" + alloc(otherOrder, "1") + "]}")
				.andExpect(status().isNotFound());
		for (String suffix : new String[] { "", "/receipt" }) {
			dentist.client().get("/api/finance/payments/" + UUID.randomUUID() + suffix).andExpect(status().isNotFound());
		}
		dentist.client().post("/api/finance/payments/" + UUID.randomUUID() + "/reverse", "{\"reason\":\"x\"}").andExpect(status().isNotFound());
		dentist.client().post("/api/finance/payments/" + payment.get("id").asString() + "/allocations/" + UUID.randomUUID() + "/release", "{\"reason\":\"x\"}")
				.andExpect(status().isNotFound());
		dentist.client().post("/api/finance/refunds", "{\"paymentId\":\"" + UUID.randomUUID() + "\",\"amount\":\"1\",\"methodId\":\"" + method + "\",\"reason\":\"x\"}")
				.andExpect(status().isNotFound());
	}

	@Test
	void withoutASessionEveryPaymentEndpointIsRejectedAndTheCsrfTokenIsMandatory() throws Exception {
		UUID id = UUID.randomUUID();
		client().get("/api/finance/payment-methods").andExpect(status().isUnauthorized());
		client().get("/api/finance/payments/" + id).andExpect(status().isUnauthorized());
		client().get("/api/finance/payments/" + id + "/receipt").andExpect(status().isUnauthorized());
		client().get("/api/finance/patients/" + id + "/account").andExpect(status().isUnauthorized());
		client().get("/api/finance/verify-balances").andExpect(status().isUnauthorized());
		Actor dentist = actor("DENTIST");
		client().primeCsrf().postWithoutCsrf("/api/finance/payments", "{}").andExpect(status().is4xxClientError());
		dentist.client().postWithoutCsrf("/api/finance/payments", "{}").andExpect(status().is4xxClientError());
	}
}
