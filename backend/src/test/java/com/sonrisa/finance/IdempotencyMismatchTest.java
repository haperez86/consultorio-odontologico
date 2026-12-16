package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Idempotency of every finance operation that carries a key (payment, work order, expense, lab payment): same key and same content
 * returns the original result; same key and different content is a 409 IDEMPOTENCY_MISMATCH that creates nothing, leaves the original
 * untouched and is audited as FAILURE; simultaneous requests with the same key are serialized. Synthetic data only.
 */
class IdempotencyMismatchTest extends ExpenseLabTestSupport {

	private long mismatchAudits(String eventType, String existingId) {
		return count("SELECT count(*) FROM audit_event WHERE event_type = '" + eventType + "' AND outcome = 'FAILURE' AND details->>'code' = 'IDEMPOTENCY_MISMATCH' AND details->>'existingId' = '"
				+ existingId + "'");
	}

	// ---- payments --------------------------------------------------------------------------------------------------

	@Test
	void aPaymentWithTheSameKeyAndSameContentReturnsTheOriginalEvenWithAllocationsInAnotherOrderAndAnEquivalentAmount() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID first = order(dentist, patient, "300");
		UUID second = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		String key = "k-" + UUID.randomUUID();
		JsonNode original = json(pay(dentist, patient, "150", method, alloc(first, "100") + "," + alloc(second, "50"), key, null)
				.andExpect(status().isCreated()));
		JsonNode again = json(pay(dentist, patient, "150.00", method, alloc(second, "50.0") + "," + alloc(first, "100.00"), key, null)
				.andExpect(status().isOk()));
		assertThat(again.get("id").asString()).isEqualTo(original.get("id").asString());
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(1);
		assertThat(cashMovements(patient)).isEqualTo(1);
	}

	@Test
	void aPaymentWithTheSameKeyAndDifferentContentIs409AndCreatesNothing() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID other = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		UUID otherMethod = method(dentist, false);
		String key = "k-" + UUID.randomUUID();
		JsonNode original = json(pay(dentist, patient, "100", method, alloc(order, "100"), key, "\"reference\":\"R1\"")
				.andExpect(status().isCreated()));
		String id = original.get("id").asString();
		List<String> variants = new ArrayList<>();
		variants.add(paymentBody(patient, "101", method, alloc(order, "101"), key, "\"reference\":\"R1\""));       // amount
		variants.add(paymentBody(patient, "100", otherMethod, alloc(order, "100"), key, "\"reference\":\"R1\""));  // method
		variants.add(paymentBody(patient, "100", method, alloc(order, "100"), key, "\"reference\":\"R2\""));       // reference
		variants.add(paymentBody(patient, "100", method, alloc(other, "100"), key, "\"reference\":\"R1\""));       // allocation target
		variants.add(paymentBody(patient, "100", method, alloc(order, "60") + "," + alloc(other, "40"), key, "\"reference\":\"R1\"")); // split
		variants.add(paymentBody(patient, "100", method, alloc(order, "100"), key,
				"\"reference\":\"R1\",\"payer\":{\"type\":\"OTHER\",\"name\":\"Pagador Sintetico\"}"));                // payer
		variants.add(paymentBody(patient, "100", method, alloc(order, "100"), key,
				"\"reference\":\"R1\",\"paidAt\":\"2020-01-01T10:00:00Z\""));                                          // paidAt sent and different
		variants.add(paymentBody(patient, "100", method, alloc(order, "100"), key, "\"reference\":\"R1\",\"note\":\"otra nota\"")); // note
		for (String body : variants) {
			dentist.client().post("/api/finance/payments", body).andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));
		}
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(1);
		assertThat(cashMovements(patient)).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM payment_allocation WHERE payment_id = '" + id + "'")).isEqualTo(1);
		JsonNode unchanged = json(dentist.client().get("/api/finance/payments/" + id).andExpect(status().isOk()));
		assertThat(unchanged.get("amount").asString()).isEqualTo("100");
		assertThat(unchanged.get("reference").asString()).isEqualTo("R1");
		assertThat(balances(dentist, patient).get("outstanding").asString()).isEqualTo("500");
		assertThat(mismatchAudits("FINANCE_PAYMENT_RECORDED", id)).isEqualTo(variants.size());
	}

	@Test
	void theSameKeyOfAnotherPatientIsAnIndependentPayment() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID p1 = patient();
		UUID p2 = patient();
		UUID o1 = order(dentist, p1, "100");
		UUID o2 = order(dentist, p2, "100");
		UUID method = method(dentist, false);
		String key = "k-" + UUID.randomUUID();
		pay(dentist, p1, "100", method, alloc(o1, "100"), key, null).andExpect(status().isCreated());
		pay(dentist, p2, "100", method, alloc(o2, "100"), key, null).andExpect(status().isCreated());
	}

	@Test
	void simultaneousIdenticalPaymentsCreateOneAndReturnTheOriginalToTheRest() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "100");
		UUID method = method(dentist, false);
		String key = "k-" + UUID.randomUUID();
		// the whole order is paid: without the key lock the losers would answer 409 OVERPAYMENT instead of the original
		List<Integer> statuses = parallel(6, i -> pay(dentist, patient, "100", method, alloc(order, "100"), key, null)
				.andReturn().getResponse().getStatus());
		assertThat(statuses).containsOnlyOnce(201).filteredOn(s -> s != 201).containsOnly(200);
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(1);
		assertThat(cashMovements(patient)).isEqualTo(1);
	}

	@Test
	void simultaneousPaymentsWithTheSameKeyButDifferentContentOneWinsAndTheRestAre409() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "1000");
		UUID method = method(dentist, false);
		String key = "k-" + UUID.randomUUID();
		List<Integer> statuses = parallel(4, i -> pay(dentist, patient, String.valueOf(100 + i), method, alloc(order, String.valueOf(100 + i)), key, null)
				.andReturn().getResponse().getStatus());
		assertThat(statuses).containsOnlyOnce(201).filteredOn(s -> s != 201).containsOnly(409);
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(1);
		assertThat(cashMovements(patient)).isEqualTo(1);
	}

	@Test
	void simultaneousPaymentsWithDifferentKeysAreAllRegisteredWithoutOverAllocating() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		List<Integer> statuses = parallel(5, i -> pay(dentist, patient, "100", method, alloc(order, "100"), "k-" + UUID.randomUUID(),
				"\"confirmPossibleDuplicate\":true").andReturn().getResponse().getStatus());
		assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(3);
		assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(2);
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(3);
		assertThat(cashMovements(patient)).isEqualTo(3);
		assertThat(balances(dentist, patient).get("outstanding").asString()).isEqualTo("0");
	}

	// ---- work orders -----------------------------------------------------------------------------------------------

	@Test
	void aWorkOrderWithTheSameKeyAndDifferentContentIs409() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		String key = "k-order-" + UUID.randomUUID();
		String body = orderBodyWithKey(patient, "Trabajo sintetico", "100", key);
		JsonNode original = json(dentist.client().post("/api/finance/orders", body).andExpect(status().isCreated()));
		dentist.client().post("/api/finance/orders", orderBodyWithKey(patient, "Trabajo sintetico", "100.00", key)).andExpect(status().isOk());
		dentist.client().post("/api/finance/orders", orderBodyWithKey(patient, "Trabajo sintetico", "250", key)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));
		dentist.client().post("/api/finance/orders", orderBodyWithKey(patient, "Otra descripcion", "100", key)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));
		assertThat(count("SELECT count(*) FROM work_order WHERE patient_id = '" + patient + "'")).isEqualTo(1);
		JsonNode after = json(dentist.client().get("/api/finance/orders/" + original.get("id").asString()).andExpect(status().isOk()));
		assertThat(after.get("agreedAmount").asString()).isEqualTo("100");
		assertThat(mismatchAudits("FINANCE_ORDER_CREATED", original.get("id").asString())).isEqualTo(2);
	}

	private static String orderBodyWithKey(UUID patient, String description, String unit, String key) {
		return "{\"patientId\":\"" + patient + "\",\"description\":\"" + description + "\",\"idempotencyKey\":\"" + key
				+ "\",\"items\":[{\"description\":\"Item sintetico\",\"quantity\":1,\"unitAmount\":\"" + unit + "\",\"reason\":\"Precio sintetico\"}]}";
	}

	@Test
	void simultaneousIdenticalWorkOrdersCreateOne() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		String body = orderBodyWithKey(patient, "Trabajo sintetico", "100", "k-order-" + UUID.randomUUID());
		List<Integer> statuses = parallel(5, i -> dentist.client().post("/api/finance/orders", body).andReturn().getResponse().getStatus());
		assertThat(statuses).containsOnlyOnce(201).filteredOn(s -> s != 201).containsOnly(200);
		assertThat(count("SELECT count(*) FROM work_order WHERE patient_id = '" + patient + "'")).isEqualTo(1);
	}

	// ---- expenses --------------------------------------------------------------------------------------------------

	@Test
	void anExpenseWithTheSameKeyAndDifferentContentIs409AndCreatesNoCashMovement() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID category = expenseCategory(dentist);
		UUID method = method(dentist, false);
		String key = "k-" + UUID.randomUUID();
		JsonNode original = json(postExpense(dentist, category, "100", method, key).andExpect(status().isCreated()));
		String id = original.get("id").asString();
		postExpense(dentist, category, "100.00", method, key).andExpect(status().isOk());
		postExpense(dentist, category, "101", method, key).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));
		postExpense(dentist, expenseCategory(dentist), "100", method, key).andExpect(status().isConflict());
		postExpense(dentist, category, "100", method(dentist, false), key).andExpect(status().isConflict());
		assertThat(count("SELECT count(*) FROM expense WHERE idempotency_key = '" + key + "'")).isEqualTo(1);
		assertThat(cash("EXPENSE", id)).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM cash_movement WHERE origin_type = 'EXPENSE' AND origin_id IN (SELECT id FROM expense WHERE idempotency_key = '" + key + "')"))
				.isEqualTo(1);
		assertThat(mismatchAudits("FINANCE_EXPENSE_RECORDED", id)).isEqualTo(3);
	}

	@Test
	void simultaneousIdenticalExpensesCreateOne() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID category = expenseCategory(dentist);
		UUID method = method(dentist, false);
		String key = "k-" + UUID.randomUUID();
		List<Integer> statuses = parallel(5, i -> postExpense(dentist, category, "100", method, key).andReturn().getResponse().getStatus());
		assertThat(statuses).containsOnlyOnce(201).filteredOn(s -> s != 201).containsOnly(200);
		assertThat(count("SELECT count(*) FROM expense WHERE idempotency_key = '" + key + "'")).isEqualTo(1);
	}

	// ---- lab payments ----------------------------------------------------------------------------------------------

	@Test
	void aLabPaymentWithTheSameKeyAndDifferentContentIs409AndCreatesNoCashMovement() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		JsonNode job = labOrder(dentist, order(dentist, patient(), "900"), laboratory, "300");
		String jobId = job.get("id").asString();
		String key = "k-" + UUID.randomUUID();
		JsonNode original = json(postLabPayment(dentist, laboratory, "100", method, labAlloc(jobId, "100"), key).andExpect(status().isCreated()));
		String id = original.get("id").asString();
		postLabPayment(dentist, laboratory, "100.00", method, labAlloc(jobId, "100.0"), key).andExpect(status().isOk());
		postLabPayment(dentist, laboratory, "150", method, labAlloc(jobId, "150"), key).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));
		postLabPayment(dentist, laboratory, "100", method, "", key).andExpect(status().isConflict());
		postLabPayment(dentist, laboratory, "100", method(dentist, false), labAlloc(jobId, "100"), key).andExpect(status().isConflict());
		assertThat(count("SELECT count(*) FROM lab_payment WHERE laboratory_id = '" + laboratory + "'")).isEqualTo(1);
		assertThat(cash("LAB_PAYMENT", id)).isEqualTo(1);
		assertThat(mismatchAudits("FINANCE_LAB_PAYMENT_RECORDED", id)).isEqualTo(3);
	}

	@Test
	void simultaneousIdenticalLabPaymentsCreateOne() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		String jobId = labOrder(dentist, order(dentist, patient(), "900"), laboratory, "100").get("id").asString();
		String key = "k-" + UUID.randomUUID();
		List<Integer> statuses = parallel(5, i -> postLabPayment(dentist, laboratory, "100", method, labAlloc(jobId, "100"), key)
				.andReturn().getResponse().getStatus());
		assertThat(statuses).containsOnlyOnce(201).filteredOn(s -> s != 201).containsOnly(200);
		assertThat(count("SELECT count(*) FROM lab_payment WHERE laboratory_id = '" + laboratory + "'")).isEqualTo(1);
	}

	// ---- support ---------------------------------------------------------------------------------------------------

	interface Call {
		int run(int index) throws Exception;
	}

	/** Runs {@code n} calls at the same instant on real threads and returns their HTTP statuses. */
	private List<Integer> parallel(int n, Call call) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(n);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Integer>> futures = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				int index = i;
				futures.add(pool.submit((Callable<Integer>) () -> {
					start.await();
					return call.run(index);
				}));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> future : futures) {
				statuses.add(future.get());
			}
			return statuses;
		}
		finally {
			pool.shutdownNow();
		}
	}
}
