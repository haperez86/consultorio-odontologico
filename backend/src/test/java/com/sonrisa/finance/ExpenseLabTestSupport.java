package com.sonrisa.finance;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;

/** Shared fixtures of the expense and laboratory tests (F3, F4). Everything is synthetic. */
public abstract class ExpenseLabTestSupport extends PaymentTestSupport {

	protected static LocalDate yesterday() {
		return LocalDate.now().minusDays(1);
	}

	/** Creates an active expense category (any admin may: finance:config:manage) and returns its id. */
	protected UUID expenseCategory(Actor admin) throws Exception {
		String code = "CAT_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		JsonNode created = json(admin.client().post("/api/finance/expense-categories", "{\"code\":\"" + code + "\",\"label\":\"Categoria sintetica " + code + "\"}")
				.andExpect(status().isCreated()));
		return UUID.fromString(created.get("id").asString());
	}

	protected static String expenseBody(LocalDate date, UUID category, String amount, UUID method, String key) {
		return "{\"expenseDate\":\"" + date + "\",\"concept\":\"Gasto sintetico\",\"categoryId\":\"" + category + "\",\"amount\":\"" + amount
				+ "\",\"methodId\":\"" + method + "\",\"responsibleName\":\"Responsable sintetico\",\"supplierName\":\"Proveedor sintetico\","
				+ "\"idempotencyKey\":\"" + key + "\"}";
	}

	protected ResultActions postExpense(Actor who, UUID category, String amount, UUID method, String key) throws Exception {
		return who.client().post("/api/finance/expenses", expenseBody(yesterday(), category, amount, method, key));
	}

	/** Registers an expense (expects 201) with a fresh idempotency key. */
	protected JsonNode expense(Actor who, UUID category, UUID method, String amount) throws Exception {
		return json(postExpense(who, category, amount, method, "k-" + UUID.randomUUID()).andExpect(status().isCreated()));
	}

	protected long cash(String originType, String originId) {
		return count("SELECT count(*) FROM cash_movement WHERE origin_type = '" + originType + "' AND origin_id = '" + originId + "'");
	}

	// ---- laboratories ----------------------------------------------------------------------------------------------

	protected UUID laboratory(Actor who) throws Exception {
		String name = "Laboratorio sintetico " + UUID.randomUUID().toString().substring(0, 8);
		JsonNode created = json(who.client().post("/api/finance/laboratories", "{\"name\":\"" + name + "\",\"contact\":\"Contacto sintetico\"}")
				.andExpect(status().isCreated()));
		return UUID.fromString(created.get("id").asString());
	}

	/** A lab job for a work order with an agreed cost (expects 201). */
	protected JsonNode labOrder(Actor who, UUID workOrder, UUID laboratory, String agreedCost) throws Exception {
		return json(who.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + workOrder + "\",\"laboratoryId\":\"" + laboratory + "\""
				+ (agreedCost == null ? "" : ",\"agreedCost\":\"" + agreedCost + "\"") + "}").andExpect(status().isCreated()));
	}

	protected static String labPaymentBody(UUID laboratory, String amount, UUID method, String allocations, String key) {
		return "{\"laboratoryId\":\"" + laboratory + "\",\"amount\":\"" + amount + "\",\"methodId\":\"" + method + "\",\"allocations\":["
				+ allocations + "],\"idempotencyKey\":\"" + key + "\"}";
	}

	protected ResultActions postLabPayment(Actor who, UUID laboratory, String amount, UUID method, String allocations, String key) throws Exception {
		return who.client().post("/api/finance/lab-payments", labPaymentBody(laboratory, amount, method, allocations, key));
	}

	/** Registers a lab payment (expects 201) with a fresh key. */
	protected JsonNode labPayment(Actor who, UUID laboratory, String amount, UUID method, String allocations) throws Exception {
		return json(postLabPayment(who, laboratory, amount, method, allocations, "k-" + UUID.randomUUID()).andExpect(status().isCreated()));
	}

	protected static String labAlloc(String labOrderId, String amount) {
		return "{\"labOrderId\":\"" + labOrderId + "\",\"amount\":\"" + amount + "\"}";
	}

	protected JsonNode labBalance(Actor who, UUID laboratory) throws Exception {
		return json(who.client().get("/api/finance/laboratories/" + laboratory + "/balance").andExpect(status().isOk()));
	}
}
