package com.sonrisa.finance;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;

/** Shared fixtures of the payment tests (F2). Everything is synthetic. */
public abstract class PaymentTestSupport extends FinanceTestSupport {

	/** Creates an active payment method (any admin may: finance:config:manage) and returns its id. */
	protected UUID method(Actor admin, boolean requiresReference) throws Exception {
		String code = "MEDIO_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase().replace('-', 'X');
		JsonNode created = json(admin.client().post("/api/finance/payment-methods",
				"{\"code\":\"" + code + "\",\"label\":\"Medio sintetico " + code + "\",\"requiresReference\":" + requiresReference + "}")
				.andExpect(status().isCreated()));
		return UUID.fromString(created.get("id").asString());
	}

	protected static String alloc(UUID order, String amount) {
		return "{\"orderId\":\"" + order + "\",\"amount\":\"" + amount + "\"}";
	}

	protected static String paymentBody(UUID patient, String amount, UUID method, String allocations, String key, String extra) {
		return "{\"patientId\":\"" + patient + "\",\"amount\":\"" + amount + "\",\"methodId\":\"" + method + "\",\"allocations\":["
				+ allocations + "],\"idempotencyKey\":\"" + key + "\"" + (extra == null ? "" : "," + extra) + "}";
	}

	protected ResultActions pay(Actor who, UUID patient, String amount, UUID method, String allocations, String key, String extra)
			throws Exception {
		return who.client().post("/api/finance/payments", paymentBody(patient, amount, method, allocations, key, extra));
	}

	/** Registers a payment (expects 201) with a fresh idempotency key and returns its view. */
	protected JsonNode pay(Actor who, UUID patient, String amount, UUID method, String allocations) throws Exception {
		return json(pay(who, patient, amount, method, allocations, "k-" + UUID.randomUUID(), "\"confirmPossibleDuplicate\":true")
				.andExpect(status().isCreated()));
	}

	protected JsonNode account(Actor who, UUID patient) throws Exception {
		return json(who.client().get("/api/finance/patients/" + patient + "/account").andExpect(status().isOk()));
	}

	protected JsonNode balances(Actor who, UUID patient) throws Exception {
		return account(who, patient).get("balances");
	}

	protected long cashMovements(UUID patient) {
		return count("""
				SELECT count(*) FROM cash_movement c WHERE
				  (c.origin_type = 'PAYMENT' AND c.origin_id IN (SELECT id FROM payment WHERE patient_id = '%1$s'))
				  OR (c.origin_type = 'PAYMENT_REVERSAL' AND c.origin_id IN (SELECT r.id FROM payment_reversal r JOIN payment p ON p.id = r.payment_id WHERE p.patient_id = '%1$s'))
				  OR (c.origin_type = 'REFUND' AND c.origin_id IN (SELECT id FROM refund WHERE patient_id = '%1$s'))""".formatted(patient));
	}

	/** An order of one custom-priced item (no catalog tariff needed) in state CREADA. */
	protected UUID order(Actor writer, UUID patient, String amount) throws Exception {
		JsonNode created = json(writer.client().post("/api/finance/orders", orderBody(patient, null, amount, "Precio sintetico"))
				.andExpect(status().isCreated()));
		return UUID.fromString(created.get("id").asString());
	}
}
