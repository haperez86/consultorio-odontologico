package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;

/**
 * Every entry of money (payments, allocations, refunds, order items and adjustments, expenses, lab costs and payments, tariffs) rejects a
 * malformed amount with a controlled 422 / 400 whose detail is in Spanish, never a 500 and never a silent rounding, and creates
 * nothing. Amounts are decimal strings of at most 12 integer digits and 2 decimals ({@code numeric(14,2)}). Synthetic data only.
 */
class AmountValidationTest extends ExpenseLabTestSupport {

	/** Raw JSON tokens (with their quotes when they are strings) that must never be accepted as an amount. */
	private static final List<String> INVALID = List.of("\"1250.505\"", "\"0.001\"", "\"1e3\"", "\"1,5\"", "\"-5\"", "\"0\"", "\"\"", "\"   \"",
			"\"1000000000000\"", "\"1000000000000.00\"", "\"1234567890123.45\"", "\"abc\"", "\"1.5.2\"", "\"+5\"", "\"0x10\"", "\"NaN\"",
			"\"1 000\"", "\"١٢٣\"", "100.123", "1e3", "-5", "1000000000000", "0", "null", "true", "{}", "[]");

	private void assertControlled(ResultActions result, String token) throws Exception {
		int status = result.andReturn().getResponse().getStatus();
		assertThat(status).as("status for %s", token).isIn(400, 422);
		String body = result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		assertThat(body).as("problem body for %s", token).contains("\"detail\"");
		assertThat(body).doesNotContain("Exception").doesNotContain("java.").doesNotContain("SQL");
	}

	private void rejectsEveryInvalid(String name, Function<String, ResultActions> send, Runnable assertNothingCreated) throws Exception {
		for (String token : INVALID) {
			assertControlled(send.apply(token), name + " <- " + token);
		}
		assertNothingCreated.run();
	}

	@FunctionalInterface
	interface Send {
		ResultActions with(String token) throws Exception;
	}

	private static Function<String, ResultActions> unchecked(Send send) {
		return token -> {
			try {
				return send.with(token);
			}
			catch (Exception ex) {
				throw new IllegalStateException(ex);
			}
		};
	}

	@Test
	void paymentsAllocationsRefundsAndCreditRejectMalformedAmounts() throws Exception {
		Actor admin = actor("ADMIN");
		UUID patient = patient();
		UUID order = order(admin, patient, "1000");
		UUID method = method(admin, false);
		JsonNode payment = pay(admin, patient, "100", method, alloc(order, "100"));
		String paymentId = payment.get("id").asString();
		long payments = count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'");
		long cash = cashMovements(patient);

		rejectsEveryInvalid("payment.amount", unchecked(t -> admin.client().post("/api/finance/payments", "{\"patientId\":\"" + patient
				+ "\",\"amount\":" + t + ",\"methodId\":\"" + method + "\",\"allocations\":[" + alloc(order, "10")
				+ "],\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\",\"confirmPossibleDuplicate\":true}")), () -> { });
		rejectsEveryInvalid("payment.allocation", unchecked(t -> admin.client().post("/api/finance/payments", "{\"patientId\":\"" + patient
				+ "\",\"amount\":\"10\",\"methodId\":\"" + method + "\",\"allocations\":[{\"orderId\":\"" + order + "\",\"amount\":" + t
				+ "}],\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\",\"confirmPossibleDuplicate\":true}")), () -> { });
		rejectsEveryInvalid("allocate", unchecked(t -> admin.client().post("/api/finance/payments/" + paymentId + "/allocations",
				"{\"allocations\":[{\"orderId\":\"" + order + "\",\"amount\":" + t + "}]}")), () -> { });
		rejectsEveryInvalid("refund", unchecked(t -> admin.client().post("/api/finance/refunds", "{\"paymentId\":\"" + paymentId
				+ "\",\"amount\":" + t + ",\"methodId\":\"" + method + "\",\"reason\":\"Motivo sintetico\"}")), () -> { });

		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(payments);
		assertThat(cashMovements(patient)).isEqualTo(cash);
		assertThat(count("SELECT count(*) FROM refund WHERE patient_id = '" + patient + "'")).isZero();
	}

	@Test
	void validPaymentAmountsAreAcceptedAndStoredExactly() throws Exception {
		Actor admin = actor("ADMIN");
		UUID patient = patient();
		UUID order = order(admin, patient, "999999999999.99");
		UUID method = method(admin, false);
		for (String ok : List.of("\"1250.5\"", "\"  12.50  \"", "100.5", "100", "\"0.01\"")) {
			ResultActions result = admin.client().post("/api/finance/payments", "{\"patientId\":\"" + patient + "\",\"amount\":" + ok
					+ ",\"methodId\":\"" + method + "\",\"allocations\":[{\"orderId\":\"" + order + "\",\"amount\":" + ok
					+ "}],\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\",\"confirmPossibleDuplicate\":true}");
			assertThat(result.andReturn().getResponse().getStatus()).as("valid %s", ok).isEqualTo(201);
		}
		// the maximum of the type: one payment of 999999999999.99 over an order of that value
		UUID big = order(admin, patient(), "999999999999.99");
		UUID bigPatient = UUID.fromString(json(admin.client().get("/api/finance/orders/" + big)).get("patientId").asString());
		JsonNode paid = pay(admin, bigPatient, "999999999999.99", method, alloc(big, "999999999999.99"));
		assertThat(paid.get("amount").asString()).isEqualTo("999999999999.99");
		assertThat(balances(admin, bigPatient).get("outstanding").asString()).isEqualTo("0");
		assertThat(balances(admin, bigPatient).get("received").asString()).isEqualTo("999999999999.99");
	}

	@Test
	void orderItemsAndAdjustmentsRejectMalformedAmounts() throws Exception {
		Actor admin = actor("ADMIN");
		UUID patient = patient();
		UUID order = order(admin, patient, "100");
		long orders = count("SELECT count(*) FROM work_order WHERE patient_id = '" + patient + "'");

		rejectsEveryInvalid("order.unitAmount", unchecked(t -> admin.client().post("/api/finance/orders", "{\"patientId\":\"" + patient
				+ "\",\"description\":\"Trabajo sintetico\",\"idempotencyKey\":\"k-" + UUID.randomUUID()
				+ "\",\"items\":[{\"description\":\"Item\",\"quantity\":1,\"unitAmount\":" + t + ",\"reason\":\"Motivo\"}]}")), () -> { });
		rejectsEveryInvalid("order.adjustment", unchecked(t -> admin.client().post("/api/finance/orders/" + order + "/adjustments",
				"{\"kind\":\"INCREASE\",\"amount\":" + t + ",\"reason\":\"Motivo sintetico\"}")), () -> { });
		assertThat(count("SELECT count(*) FROM work_order WHERE patient_id = '" + patient + "'")).isEqualTo(orders);
		assertThat(json(admin.client().get("/api/finance/orders/" + order)).get("agreedAmount").asString()).isEqualTo("100");
	}

	@Test
	void anOrderCannotExceedTheMaximumByItemsOrByAdjustments() throws Exception {
		Actor admin = actor("ADMIN");
		UUID patient = patient();
		// 2 x 600000000000 = 1.2e12: beyond the maximum of the column type
		admin.client().post("/api/finance/orders", "{\"patientId\":\"" + patient + "\",\"description\":\"Trabajo sintetico\",\"idempotencyKey\":\"k-"
				+ UUID.randomUUID() + "\",\"items\":[{\"description\":\"Item\",\"quantity\":2,\"unitAmount\":\"600000000000\",\"reason\":\"Motivo\"}]}")
				.andExpect(status().isUnprocessableEntity());
		UUID order = order(admin, patient, "999999999999.99");
		admin.client().post("/api/finance/orders/" + order + "/adjustments", "{\"kind\":\"INCREASE\",\"amount\":\"0.01\",\"reason\":\"Motivo sintetico\"}")
				.andExpect(status().isUnprocessableEntity());
		assertThat(json(admin.client().get("/api/finance/orders/" + order)).get("agreedAmount").asString()).isEqualTo("999999999999.99");
	}

	@Test
	void expensesRejectMalformedAmountsAndAcceptTheLimit() throws Exception {
		Actor admin = actor("ADMIN");
		UUID category = expenseCategory(admin);
		UUID method = method(admin, false);
		long expenses = count("SELECT count(*) FROM expense WHERE category_id = '" + category + "'");
		rejectsEveryInvalid("expense.amount", unchecked(t -> admin.client().post("/api/finance/expenses", "{\"expenseDate\":\"" + yesterday()
				+ "\",\"concept\":\"Gasto sintetico\",\"categoryId\":\"" + category + "\",\"amount\":" + t + ",\"methodId\":\"" + method
				+ "\",\"responsibleName\":\"Responsable\",\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\"}")), () -> { });
		assertThat(count("SELECT count(*) FROM expense WHERE category_id = '" + category + "'")).isEqualTo(expenses);
		JsonNode ok = expense(admin, category, method, "999999999999.99");
		assertThat(ok.get("amount").asString()).isEqualTo("999999999999.99");
		assertThat(cash("EXPENSE", ok.get("id").asString())).isEqualTo(1);
		postExpense(admin, category, "1000000000000", method, "k-" + UUID.randomUUID()).andExpect(status().isUnprocessableEntity());
	}

	@Test
	void laboratoryAmountsRejectMalformedValues() throws Exception {
		Actor admin = actor("ADMIN");
		UUID laboratory = laboratory(admin);
		UUID method = method(admin, false);
		UUID workOrder = order(admin, patient(), "900");
		String job = labOrder(admin, workOrder, laboratory, "300").get("id").asString();
		UUID service = service();
		long jobs = count("SELECT count(*) FROM lab_order WHERE laboratory_id = '" + laboratory + "'");

		// agreedCost is optional: an empty text means "not informed" (no cost yet), so the blank tokens are not an error here
		for (String token : INVALID.stream().filter(t -> !t.startsWith("\"  ") && !t.equals("\"\"") && !t.equals("null")).toList()) {
			assertControlled(admin.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + workOrder + "\",\"laboratoryId\":\""
					+ laboratory + "\",\"agreedCost\":" + token + "}"), "lab.agreedCost <- " + token);
		}
		rejectsEveryInvalid("lab.cost", unchecked(t -> admin.client().post("/api/finance/lab-orders/" + job + "/costs",
				"{\"amount\":" + t + ",\"kind\":\"ADJUSTED\",\"reason\":\"Motivo sintetico\"}")), () -> { });
		rejectsEveryInvalid("lab.costReference", unchecked(t -> admin.client().post("/api/finance/laboratories/" + laboratory + "/cost-references",
				"{\"serviceId\":\"" + service + "\",\"amount\":" + t + ",\"reason\":\"Motivo sintetico\"}")), () -> { });
		rejectsEveryInvalid("lab.payment.amount", unchecked(t -> admin.client().post("/api/finance/lab-payments", "{\"laboratoryId\":\""
				+ laboratory + "\",\"amount\":" + t + ",\"methodId\":\"" + method + "\",\"allocations\":[" + labAlloc(job, "10")
				+ "],\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\"}")), () -> { });
		rejectsEveryInvalid("lab.payment.allocation", unchecked(t -> admin.client().post("/api/finance/lab-payments", "{\"laboratoryId\":\""
				+ laboratory + "\",\"amount\":\"10\",\"methodId\":\"" + method + "\",\"allocations\":[{\"labOrderId\":\"" + job
				+ "\",\"amount\":" + t + "}],\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\"}")), () -> { });
		assertThat(count("SELECT count(*) FROM lab_order WHERE laboratory_id = '" + laboratory + "'")).isEqualTo(jobs);
		assertThat(count("SELECT count(*) FROM lab_payment WHERE laboratory_id = '" + laboratory + "'")).isZero();
		assertThat(count("SELECT count(*) FROM lab_cost WHERE lab_order_id = '" + job + "'")).isEqualTo(1);
		// the limit is a valid cost
		UUID second = order(admin, patient(), "900");
		assertThat(labOrder(admin, second, laboratory, "999999999999.99").get("cost").asString()).isEqualTo("999999999999.99");
	}

	@Test
	void tariffsRejectMalformedAmountsAndAcceptTheLimit() throws Exception {
		Actor admin = actor("ADMIN");
		UUID service = service();
		rejectsEveryInvalid("tariff.amount", unchecked(t -> admin.client().post("/api/services/" + service + "/prices",
				"{\"priceType\":\"FIXED\",\"amount\":" + t + ",\"reason\":\"Motivo sintetico\",\"validate\":true}")), () -> { });
		assertThat(count("SELECT count(*) FROM service_price WHERE service_id = '" + service + "'")).isZero();
		// the tariff is mirrored into service.reference_price numeric(12,2): its limit is 9999999999.99
		admin.client().post("/api/services/" + service + "/prices", tariffBody("FIXED", "9999999999.99", null, "Limite", true))
				.andExpect(status().isCreated());
		// above the column limit: a controlled 422, never a 500 from numeric(12,2)
		admin.client().post("/api/services/" + service + "/prices", tariffBody("FIXED", "10000000000", null, "Excede", true))
				.andExpect(status().isUnprocessableEntity());
	}

	@Test
	void anUnparsableBodyIsA400NotA500() throws Exception {
		Actor admin = actor("ADMIN");
		List<String> bodies = new ArrayList<>(List.of("{", "not json", "{\"amount\":", "[1,2]"));
		for (String body : bodies) {
			int status = admin.client().post("/api/finance/payments", body).andReturn().getResponse().getStatus();
			assertThat(status).as(body).isIn(400, 422);
		}
	}
}
