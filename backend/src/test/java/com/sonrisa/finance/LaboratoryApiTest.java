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
 * F4 (V25) through the API: laboratories, lab jobs with explicit separate dates, versioned costs, payments to laboratories with allocations
 * and voids, the cost/payment separation (S4), real concurrency, permissions (RF-127: the assistant has no access) and the guarantee that no
 * order or patient view carries a lab cost (CA-44, CA-54). CA-45, CA-48. Synthetic data only.
 */
class LaboratoryApiTest extends ExpenseLabTestSupport {

	private String labOrderId(JsonNode labOrder) {
		return labOrder.get("id").asString();
	}

	private JsonNode labOrderOf(Actor who, String id) throws Exception {
		return json(who.client().get("/api/finance/lab-orders/" + id).andExpect(status().isOk()));
	}

	private String body(Actor who, String url) throws Exception {
		return who.client().get(url).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}

	@Test
	void theCostOfAJobIsNotWhatWasPaidToTheLaboratoryAndEachPaymentWritesOneOutgoingCashMovement() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID workOrder = order(dentist, patient, "900");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		JsonNode job = labOrder(dentist, workOrder, laboratory, "500");
		String id = labOrderId(job);
		assertThat(job.get("cost").asString()).isEqualTo("500");
		assertThat(job.get("paid").asString()).isEqualTo("0");
		assertThat(job.get("outstanding").asString()).isEqualTo("500");
		assertThat(job.get("costs").size()).isEqualTo(1);
		assertThat(job.get("costs").get(0).get("kind").asString()).isEqualTo("AGREED");

		// the cost alone moved no money
		assertThat(count("SELECT count(*) FROM cash_movement WHERE origin_type LIKE 'LAB%' AND origin_id IN (SELECT id FROM lab_payment WHERE laboratory_id = '"
				+ laboratory + "')")).isZero();
		// a payment that is not assigned to any job: the cost and the outstanding do not change, the money stays unapplied
		JsonNode unassigned = labPayment(dentist, laboratory, "200", method, "");
		assertThat(unassigned.get("number").asString()).matches("LP-\\d{6}");
		assertThat(unassigned.get("applied").asString()).isEqualTo("0");
		assertThat(unassigned.get("unapplied").asString()).isEqualTo("200");
		JsonNode afterUnassigned = labOrderOf(dentist, id);
		assertThat(afterUnassigned.get("cost").asString()).isEqualTo("500");
		assertThat(afterUnassigned.get("outstanding").asString()).isEqualTo("500");
		JsonNode balance = labBalance(dentist, laboratory);
		assertThat(balance.get("costRegistered").asString()).isEqualTo("500");
		assertThat(balance.get("paid").asString()).isEqualTo("0");
		assertThat(balance.get("outstanding").asString()).isEqualTo("500");
		assertThat(balance.get("unappliedPayments").asString()).isEqualTo("200");

		// partial payments, then the total
		JsonNode partial = labPayment(dentist, laboratory, "300", method, labAlloc(id, "300"));
		assertThat(partial.get("applied").asString()).isEqualTo("300");
		assertThat(labOrderOf(dentist, id).get("outstanding").asString()).isEqualTo("200");
		labPayment(dentist, laboratory, "200", method, labAlloc(id, "200"));
		JsonNode paid = labOrderOf(dentist, id);
		assertThat(paid.get("paid").asString()).isEqualTo("500");
		assertThat(paid.get("outstanding").asString()).isEqualTo("0");
		assertThat(paid.get("cost").asString()).isEqualTo("500");
		JsonNode finalBalance = labBalance(dentist, laboratory);
		assertThat(finalBalance.get("paid").asString()).isEqualTo("500");
		assertThat(finalBalance.get("outstanding").asString()).isEqualTo("0");
		assertThat(finalBalance.get("unappliedPayments").asString()).isEqualTo("200");
		assertThat(finalBalance.get("orders").size()).isEqualTo(1);

		// exactly one OUT movement per payment, in the same amount and method
		assertThat(count("SELECT count(*) FROM cash_movement c JOIN lab_payment p ON c.origin_id = p.id WHERE p.laboratory_id = '" + laboratory
				+ "' AND c.origin_type = 'LAB_PAYMENT' AND c.direction = 'OUT' AND c.amount = p.amount AND c.method_id = '" + method + "'")).isEqualTo(3);
		assertThat(count("SELECT count(*) FROM lab_payment WHERE laboratory_id = '" + laboratory + "'")).isEqualTo(3);
		assertThat(auditCount("FINANCE_LAB_PAYMENT_RECORDED", dentist.email())).isEqualTo(3);
		// a lab payment is never an expense (RF-109) and the money received from the patient is untouched
		assertThat(count("SELECT count(*) FROM cash_movement WHERE origin_type IN ('EXPENSE', 'EXPENSE_VOID') AND origin_id IN (SELECT id FROM lab_payment)")).isZero();
		assertThat(balances(dentist, patient).get("received").asString()).isEqualTo("0");
	}

	@Test
	void costsAreVersionedAdjustmentsNeedAReasonAndCannotFallBelowWhatIsPaid() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID workOrder = order(dentist, patient(), "900");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		String id = labOrderId(labOrder(dentist, workOrder, laboratory, null));
		assertThat(labOrderOf(dentist, id).get("cost").isNull()).as("no cost yet").isTrue();
		// no cost means nothing is owed: a payment cannot be assigned to it
		postLabPayment(dentist, laboratory, "10", method, labAlloc(id, "10"), "k-" + UUID.randomUUID()).andExpect(status().isConflict());
		String url = "/api/finance/lab-orders/" + id + "/costs";
		dentist.client().post(url, "{\"amount\":\"400\",\"kind\":\"ADJUSTED\",\"reason\":\"No hay costo previo\"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(url, "{\"amount\":\"0\",\"kind\":\"AGREED\"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(url, "{\"amount\":\"400.555\",\"kind\":\"AGREED\"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(url, "{\"amount\":\"400\",\"kind\":\"AGREED\"}").andExpect(status().isCreated()).andExpect(jsonPath("$.cost").value("400"));
		dentist.client().post(url, "{\"amount\":\"450\",\"kind\":\"AGREED\"}").andExpect(status().isUnprocessableEntity());
		dentist.client().post(url, "{\"amount\":\"450\",\"kind\":\"ADJUSTED\"}").andExpect(status().isUnprocessableEntity());
		JsonNode adjusted = json(dentist.client().post(url, "{\"amount\":\"450\",\"kind\":\"ADJUSTED\",\"reason\":\"Material adicional\"}").andExpect(status().isCreated()));
		assertThat(adjusted.get("cost").asString()).isEqualTo("450");
		assertThat(adjusted.get("costs").size()).isEqualTo(2);
		assertThat(adjusted.get("costs").get(0).get("amount").asString()).isEqualTo("400");
		assertThat(adjusted.get("costs").get(1).get("kind").asString()).isEqualTo("ADJUSTED");
		assertThat(adjusted.get("costs").get(1).get("reason").asString()).isEqualTo("Material adicional");
		labPayment(dentist, laboratory, "300", method, labAlloc(id, "300"));
		dentist.client().post(url, "{\"amount\":\"250\",\"kind\":\"ADJUSTED\",\"reason\":\"Rebaja\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("COST_BELOW_PAID"));
		assertThat(labOrderOf(dentist, id).get("cost").asString()).isEqualTo("450");
		dentist.client().post(url, "{\"amount\":\"300\",\"kind\":\"ADJUSTED\",\"reason\":\"Rebaja hasta lo pagado\"}").andExpect(status().isCreated());
		assertThat(labOrderOf(dentist, id).get("outstanding").asString()).isEqualTo("0");
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_LAB_COST_RECORDED' AND outcome = 'FAILURE' AND details->>'labOrderId' = '"
				+ id + "' AND details->>'code' = 'COST_BELOW_PAID'")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM lab_cost WHERE lab_order_id = '" + id + "'")).isEqualTo(3);
	}

	@Test
	void onePaymentCoversSeveralJobsAndLeavesTheRestUnapplied() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		String first = labOrderId(labOrder(dentist, order(dentist, patient(), "900"), laboratory, "300"));
		String second = labOrderId(labOrder(dentist, order(dentist, patient(), "900"), laboratory, "200"));
		JsonNode payment = labPayment(dentist, laboratory, "600", method, labAlloc(first, "300") + "," + labAlloc(second, "150"));
		assertThat(payment.get("allocations").size()).isEqualTo(2);
		assertThat(payment.get("applied").asString()).isEqualTo("450");
		assertThat(payment.get("unapplied").asString()).isEqualTo("150");
		assertThat(labOrderOf(dentist, first).get("outstanding").asString()).isEqualTo("0");
		assertThat(labOrderOf(dentist, second).get("outstanding").asString()).isEqualTo("50");
		JsonNode balance = labBalance(dentist, laboratory);
		assertThat(balance.get("costRegistered").asString()).isEqualTo("500");
		assertThat(balance.get("paid").asString()).isEqualTo("450");
		assertThat(balance.get("outstanding").asString()).isEqualTo("50");
		assertThat(balance.get("unappliedPayments").asString()).isEqualTo("150");
		assertThat(cash("LAB_PAYMENT", payment.get("id").asString())).isEqualTo(1);
		// the sum of the allocations cannot exceed the payment, nor a job twice in one payment
		postLabPayment(dentist, laboratory, "100", method, labAlloc(second, "60") + "," + labAlloc(first, "50"), "k-" + UUID.randomUUID())
				.andExpect(status().isUnprocessableEntity());
		postLabPayment(dentist, laboratory, "100", method, labAlloc(second, "20") + "," + labAlloc(second, "20"), "k-" + UUID.randomUUID())
				.andExpect(status().isUnprocessableEntity());
	}

	@Test
	void anAllocationAboveTheOutstandingCostIsRejectedWithOverpaymentAndLeavesNothing() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID laboratory = laboratory(dentist);
		UUID other = laboratory(dentist);
		UUID method = method(dentist, false);
		String job = labOrderId(labOrder(dentist, order(dentist, patient(), "900"), laboratory, "300"));
		labPayment(dentist, laboratory, "200", method, labAlloc(job, "200"));
		postLabPayment(dentist, laboratory, "150", method, labAlloc(job, "150"), "k-" + UUID.randomUUID()).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("OVERPAYMENT"));
		assertThat(count("SELECT count(*) FROM lab_payment WHERE laboratory_id = '" + laboratory + "'")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM cash_movement c JOIN lab_payment p ON c.origin_id = p.id WHERE p.laboratory_id = '" + laboratory + "'")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_LAB_PAYMENT_RECORDED' AND outcome = 'FAILURE' AND details->>'labOrderId' = '"
				+ job + "' AND details->>'code' = 'OVERPAYMENT'")).isEqualTo(1);
		// exactly the outstanding is accepted
		labPayment(dentist, laboratory, "100", method, labAlloc(job, "100"));
		assertThat(labOrderOf(dentist, job).get("outstanding").asString()).isEqualTo("0");
		// a job of another laboratory, or one that does not exist, is not found
		postLabPayment(dentist, other, "10", method, labAlloc(job, "10"), "k-" + UUID.randomUUID()).andExpect(status().isNotFound());
		postLabPayment(dentist, laboratory, "10", method, labAlloc(UUID.randomUUID().toString(), "10"), "k-" + UUID.randomUUID()).andExpect(status().isNotFound());
	}

	@Test
	void twoSimultaneousPaymentsOfTheFullCostAreNotBothAccepted() throws Exception {
		Actor first = actor("DENTIST");
		Actor second = actor("ADMIN");
		UUID laboratory = laboratory(first);
		UUID method = method(first, false);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 5; round++) {
				String job = labOrderId(labOrder(first, order(first, patient(), "900"), laboratory, "300"));
				CountDownLatch start = new CountDownLatch(1);
				List<Future<Integer>> results = new ArrayList<>();
				for (Actor who : List.of(first, second)) {
					results.add(pool.submit((Callable<Integer>) () -> {
						start.await();
						return postLabPayment(who, laboratory, "300", method, labAlloc(job, "300"), "k-" + UUID.randomUUID()).andReturn().getResponse().getStatus();
					}));
				}
				start.countDown();
				List<Integer> statuses = new ArrayList<>();
				for (Future<Integer> result : results) {
					statuses.add(result.get());
				}
				assertThat(statuses).as("round " + round).containsExactlyInAnyOrder(201, 409);
				assertThat(count("SELECT count(*) FROM lab_order_balance_v WHERE lab_order_id = '" + job + "' AND paid > cost")).isZero();
				assertThat(count("SELECT count(*) FROM lab_payment_allocation WHERE lab_order_id = '" + job + "'")).isEqualTo(1);
			}
			assertThat(count("SELECT count(*) FROM lab_payment WHERE laboratory_id = '" + laboratory + "'")).isEqualTo(5);
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void theSameIdempotencyKeyReturnsTheSameLabPaymentWithoutDuplicatingTheCash() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		String job = labOrderId(labOrder(dentist, order(dentist, patient(), "900"), laboratory, "300"));
		String key = "k-" + UUID.randomUUID();
		JsonNode first = json(postLabPayment(dentist, laboratory, "100", method, labAlloc(job, "100"), key).andExpect(status().isCreated()));
		JsonNode second = json(postLabPayment(dentist, laboratory, "100", method, labAlloc(job, "100"), key).andExpect(status().isOk()));
		assertThat(second.get("id").asString()).isEqualTo(first.get("id").asString());
		assertThat(count("SELECT count(*) FROM lab_payment WHERE laboratory_id = '" + laboratory + "'")).isEqualTo(1);
		assertThat(cash("LAB_PAYMENT", first.get("id").asString())).isEqualTo(1);
		assertThat(labOrderOf(dentist, job).get("paid").asString()).isEqualTo("100");
	}

	@Test
	void voidingALabPaymentKeepsTheOriginalRestoresTheOutstandingAndAddsOneIncomingMovement() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		String job = labOrderId(labOrder(dentist, order(dentist, patient(), "900"), laboratory, "300"));
		JsonNode payment = labPayment(dentist, laboratory, "300", method, labAlloc(job, "300"));
		String id = payment.get("id").asString();
		assistant.client().post("/api/finance/lab-payments/" + id + "/void", "{\"reason\":\"Error\"}").andExpect(status().isForbidden());
		dentist.client().post("/api/finance/lab-payments/" + id + "/void", "{\"reason\":\"\"}").andExpect(status().isUnprocessableEntity());
		JsonNode voided = json(dentist.client().post("/api/finance/lab-payments/" + id + "/void", "{\"reason\":\"Pago equivocado\"}").andExpect(status().isOk()));
		assertThat(voided.get("status").asString()).isEqualTo("VOIDED");
		assertThat(voided.get("amount").asString()).isEqualTo("300");
		assertThat(voided.get("voided").get("reason").asString()).isEqualTo("Pago equivocado");
		assertThat(voided.get("voided").get("actorName").asString()).isNotBlank();
		assertThat(voided.get("allocations").size()).as("the allocation stays visible").isEqualTo(1);
		assertThat(voided.get("applied").asString()).isEqualTo("0");
		assertThat(voided.get("unapplied").asString()).isEqualTo("0");
		assertThat(labOrderOf(dentist, job).get("outstanding").asString()).isEqualTo("300");
		assertThat(count("SELECT count(*) FROM lab_payment WHERE id = '" + id + "'")).isEqualTo(1);
		assertThat(cash("LAB_PAYMENT", id)).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM cash_movement c JOIN lab_payment_void v ON c.origin_id = v.id WHERE v.lab_payment_id = '" + id
				+ "' AND c.origin_type = 'LAB_PAYMENT_VOID' AND c.direction = 'IN' AND c.amount = 300")).isEqualTo(1);
		dentist.client().post("/api/finance/lab-payments/" + id + "/void", "{\"reason\":\"Otra vez\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ALREADY_VOIDED"));
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_LAB_PAYMENT_VOIDED' AND outcome = 'FAILURE' AND details->>'labPaymentId' = '" + id + "'")).isEqualTo(1);
		// the freed cost can be paid again
		labPayment(dentist, laboratory, "300", method, labAlloc(job, "300"));
		assertThat(labOrderOf(dentist, job).get("outstanding").asString()).isEqualTo("0");
		assertThat(json(dentist.client().get("/api/finance/lab-payments?laboratoryId=" + laboratory).andExpect(status().isOk())).size()).isEqualTo(2);
	}

	@Test
	void theDatesAreExplicitSeparateSetOnceAndChangingOneNeedsAReasonAndKeepsAnEvent() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID workOrder = order(dentist, patient(), "900");
		UUID laboratory = laboratory(dentist);
		JsonNode job = labOrder(dentist, workOrder, laboratory, "100");
		String id = labOrderId(job);
		assertThat(job.get("dates").get("requestedOn").isNull() && job.get("dates").get("receivedOn").isNull() && job.get("dates").get("deliveredOn").isNull()).isTrue();
		String url = "/api/finance/lab-orders/" + id + "/dates";
		dentist.client().put(url, "{}").andExpect(status().isUnprocessableEntity());
		// each date is independent: setting the received date neither sets nor implies the others
		JsonNode received = json(dentist.client().put(url, "{\"receivedOn\":\"2026-03-10\"}").andExpect(status().isOk()));
		assertThat(received.get("dates").get("receivedOn").asString()).isEqualTo("2026-03-10");
		assertThat(received.get("dates").get("requestedOn").isNull()).isTrue();
		assertThat(received.get("dates").get("deliveredOn").isNull()).isTrue();
		dentist.client().put(url, "{\"requestedOn\":\"2026-03-01\",\"deliveredOn\":\"2026-03-12\"}").andExpect(status().isOk());
		JsonNode all = labOrderOf(dentist, id);
		assertThat(all.get("dates").get("requestedOn").asString()).isEqualTo("2026-03-01");
		assertThat(all.get("dates").get("receivedOn").asString()).isEqualTo("2026-03-10");
		assertThat(all.get("dates").get("deliveredOn").asString()).isEqualTo("2026-03-12");
		assertThat(all.get("dateEvents").size()).isEqualTo(3);
		// repeating the same value is not a change; a different value needs a reason and keeps the previous one
		dentist.client().put(url, "{\"receivedOn\":\"2026-03-10\"}").andExpect(status().isOk());
		assertThat(labOrderOf(dentist, id).get("dateEvents").size()).isEqualTo(3);
		dentist.client().put(url, "{\"receivedOn\":\"2026-03-11\"}").andExpect(status().isUnprocessableEntity());
		JsonNode changed = json(dentist.client().put(url, "{\"receivedOn\":\"2026-03-11\",\"reason\":\"Fecha mal digitada\"}").andExpect(status().isOk()));
		assertThat(changed.get("dates").get("receivedOn").asString()).isEqualTo("2026-03-11");
		assertThat(changed.get("dateEvents").size()).isEqualTo(4);
		JsonNode event = changed.get("dateEvents").get(3);
		assertThat(event.get("kind").asString()).isEqualTo("RECEIVED");
		assertThat(event.get("previousOn").asString()).isEqualTo("2026-03-10");
		assertThat(event.get("reason").asString()).isEqualTo("Fecha mal digitada");
		assertThat(auditCount("FINANCE_LAB_ORDER_DATES_CHANGED", dentist.email())).isEqualTo(3);
		// the dates never touched the cost or the payments
		assertThat(changed.get("cost").asString()).isEqualTo("100");
		assertThat(changed.get("paid").asString()).isEqualTo("0");
	}

	@Test
	void creatingAJobValidatesTheOrderTheItemAndTheLaboratory() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID workOrder = order(dentist, patient, "900");
		UUID otherOrder = order(dentist, patient, "900");
		UUID laboratory = laboratory(dentist);
		String itemOfOther = jdbc.sql("SELECT id FROM work_order_item WHERE order_id = :o").param("o", otherOrder).query(String.class).single();
		String itemOfOrder = jdbc.sql("SELECT id FROM work_order_item WHERE order_id = :o").param("o", workOrder).query(String.class).single();
		dentist.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + UUID.randomUUID() + "\",\"laboratoryId\":\"" + laboratory + "\"}").andExpect(status().isNotFound());
		dentist.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + workOrder + "\",\"laboratoryId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isNotFound());
		dentist.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + workOrder + "\",\"workOrderItemId\":\"" + itemOfOther + "\",\"laboratoryId\":\"" + laboratory + "\"}")
				.andExpect(status().isUnprocessableEntity());
		dentist.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + workOrder + "\",\"laboratoryId\":\"" + laboratory + "\",\"agreedCost\":\"-1\"}")
				.andExpect(status().isUnprocessableEntity());
		JsonNode job = json(dentist.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + workOrder + "\",\"workOrderItemId\":\"" + itemOfOrder
				+ "\",\"laboratoryId\":\"" + laboratory + "\",\"requestedOn\":\"2026-03-01\",\"agreedCost\":\"120.50\",\"note\":\"Corona sintetica\"}").andExpect(status().isCreated()));
		assertThat(job.get("cost").asString()).isEqualTo("120.50");
		assertThat(job.get("dates").get("requestedOn").asString()).isEqualTo("2026-03-01");
		assertThat(job.get("workOrderItemId").asString()).isEqualTo(itemOfOrder);
		assertThat(job.get("workOrderNumber").asString()).startsWith("OT-");
		// filters
		assertThat(json(dentist.client().get("/api/finance/lab-orders?workOrderId=" + workOrder).andExpect(status().isOk())).size()).isEqualTo(1);
		assertThat(json(dentist.client().get("/api/finance/lab-orders?workOrderId=" + otherOrder).andExpect(status().isOk())).size()).isZero();
		assertThat(json(dentist.client().get("/api/finance/lab-orders?laboratoryId=" + laboratory).andExpect(status().isOk())).size()).isEqualTo(1);
		// an inactive laboratory takes no new jobs nor payments
		dentist.client().put("/api/finance/laboratories/" + laboratory, "{\"name\":\"Laboratorio desactivado\",\"active\":false}").andExpect(status().isOk());
		dentist.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + workOrder + "\",\"laboratoryId\":\"" + laboratory + "\"}").andExpect(status().isUnprocessableEntity());
		postLabPayment(dentist, laboratory, "10", method(dentist, false), "", "k-" + UUID.randomUUID()).andExpect(status().isUnprocessableEntity());
	}

	@Test
	void laboratoriesAreAdministrableAndTheReferenceCostKeepsItsHistory() throws Exception {
		Actor dentist = actor("DENTIST");
		JsonNode created = json(dentist.client().post("/api/finance/laboratories", "{\"name\":\"Laboratorio Unico Sintetico\",\"contact\":\"3000000000\"}").andExpect(status().isCreated()));
		String id = created.get("id").asString();
		assertThat(created.get("active").asBoolean()).isTrue();
		dentist.client().post("/api/finance/laboratories", "{\"name\":\"laboratorio unico SINTETICO\"}").andExpect(status().isConflict());
		dentist.client().post("/api/finance/laboratories", "{\"name\":\"  \"}").andExpect(status().isUnprocessableEntity());
		dentist.client().put("/api/finance/laboratories/" + id, "{\"name\":\"Laboratorio Unico Sintetico\",\"contact\":\"Nuevo contacto\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.contact").value("Nuevo contacto"));
		dentist.client().put("/api/finance/laboratories/" + UUID.randomUUID(), "{\"name\":\"x\"}").andExpect(status().isNotFound());
		UUID service = service();
		String url = "/api/finance/laboratories/" + id + "/cost-references";
		dentist.client().post(url, "{\"serviceId\":\"" + service + "\",\"amount\":\"80\"}").andExpect(status().isCreated());
		dentist.client().post(url, "{\"serviceId\":\"" + service + "\",\"amount\":\"95\",\"reason\":\"Nueva lista\"}").andExpect(status().isCreated());
		dentist.client().post(url, "{\"serviceId\":\"" + UUID.randomUUID() + "\",\"amount\":\"95\"}").andExpect(status().isUnprocessableEntity());
		JsonNode history = json(dentist.client().get(url).andExpect(status().isOk()));
		assertThat(history.size()).isEqualTo(2);
		assertThat(history.get(0).get("amount").asString()).isEqualTo("95");
		// a reference cost never creates a cost of a job
		assertThat(labBalance(dentist, UUID.fromString(id)).get("costRegistered").asString()).isEqualTo("0");
		assertThat(auditCount("FINANCE_LABORATORY_CHANGED", dentist.email())).isEqualTo(2);
		assertThat(auditCount("FINANCE_LAB_COST_REFERENCE_RECORDED", dentist.email())).isEqualTo(2);
	}

	@Test
	void theAssistantHasNoAccessToLaboratoriesAndNoOtherViewExposesTheirCosts() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID patient = patient();
		UUID workOrder = order(dentist, patient, "900");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		String job = labOrderId(labOrder(dentist, workOrder, laboratory, "387654"));
		labPayment(dentist, laboratory, "123456", method, labAlloc(job, "123456"));

		assistant.client().get("/api/finance/laboratories").andExpect(status().isForbidden());
		assistant.client().get("/api/finance/laboratories/" + laboratory + "/balance").andExpect(status().isForbidden());
		assistant.client().get("/api/finance/laboratories/" + laboratory + "/cost-references").andExpect(status().isForbidden());
		assistant.client().post("/api/finance/laboratories", "{\"name\":\"No\"}").andExpect(status().isForbidden());
		assistant.client().get("/api/finance/lab-orders").andExpect(status().isForbidden());
		assistant.client().get("/api/finance/lab-orders/" + job).andExpect(status().isForbidden());
		assistant.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + workOrder + "\",\"laboratoryId\":\"" + laboratory + "\"}").andExpect(status().isForbidden());
		assistant.client().put("/api/finance/lab-orders/" + job + "/dates", "{\"receivedOn\":\"2026-03-10\"}").andExpect(status().isForbidden());
		assistant.client().post("/api/finance/lab-orders/" + job + "/costs", "{\"amount\":\"1\",\"kind\":\"ADJUSTED\",\"reason\":\"x\"}").andExpect(status().isForbidden());
		assistant.client().get("/api/finance/lab-payments").andExpect(status().isForbidden());
		assertThat(postLabPayment(assistant, laboratory, "10", method, "", "k-" + UUID.randomUUID()).andReturn().getResponse().getStatus()).isEqualTo(403);
		client().get("/api/finance/laboratories").andExpect(status().isUnauthorized());
		client().get("/api/finance/lab-orders").andExpect(status().isUnauthorized());
		dentist.client().get("/api/finance/lab-orders/" + UUID.randomUUID()).andExpect(status().isNotFound());
		dentist.client().get("/api/finance/lab-payments/" + UUID.randomUUID()).andExpect(status().isNotFound());

		// CA-44: no work order, account or payment view of the patient carries a laboratory cost or payment (neither for who may read them)
		for (Actor who : List.of(assistant, dentist)) {
			for (String text : List.of(body(who, "/api/finance/orders/" + workOrder), body(who, "/api/finance/orders?patientId=" + patient),
					body(who, "/api/finance/patients/" + patient + "/account"))) {
				// the generic order-log note (RF-098) is the only mention of a job allowed in an order view
				assertThat(text.replace("Trabajo de laboratorio asociado", "")).doesNotContain("387654").doesNotContain("123456").doesNotContainIgnoringCase("laborator").doesNotContainIgnoringCase("labCost");
			}
		}
		JsonNode orderJson = json(dentist.client().get("/api/finance/orders/" + workOrder).andExpect(status().isOk()));
		assertThat(orderJson.propertyNames()).noneMatch(name -> name.toLowerCase().contains("lab"));
		// the cash ledger entries of the laboratory are not part of any patient balance
		assertThat(balances(dentist, patient).get("received").asString()).isEqualTo("0");
	}

	@Test
	void auditDetailsOfLabOperationsCarryIdentifiersAndAmountsButNoFreeText() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID laboratory = laboratory(dentist);
		UUID method = method(dentist, false);
		String job = labOrderId(json(dentist.client().post("/api/finance/lab-orders", "{\"workOrderId\":\"" + order(dentist, patient(), "900")
				+ "\",\"laboratoryId\":\"" + laboratory + "\",\"agreedCost\":\"100\",\"note\":\"Nota privada sintetica\"}").andExpect(status().isCreated())));
		dentist.client().post("/api/finance/lab-orders/" + job + "/costs", "{\"amount\":\"150\",\"kind\":\"ADJUSTED\",\"reason\":\"Motivo reservado sintetico\"}").andExpect(status().isCreated());
		JsonNode payment = json(dentist.client().post("/api/finance/lab-payments", "{\"laboratoryId\":\"" + laboratory + "\",\"amount\":\"50\",\"methodId\":\"" + method
				+ "\",\"reference\":\"Ref reservada\",\"note\":\"Nota de pago\",\"allocations\":[" + labAlloc(job, "50") + "],\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\"}")
				.andExpect(status().isCreated()));
		dentist.client().post("/api/finance/lab-payments/" + payment.get("id").asString() + "/void", "{\"reason\":\"Motivo de anulacion reservado\"}").andExpect(status().isOk());
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE actor_email = :e AND event_type LIKE 'FINANCE_LAB%'")
				.param("e", dentist.email()).query(String.class).single();
		assertThat(details).contains(job).contains(payment.get("id").asString())
				.doesNotContain("Nota privada").doesNotContain("Motivo reservado").doesNotContain("Ref reservada").doesNotContain("Nota de pago")
				.doesNotContain("Motivo de anulacion");
		assertThat(auditCount("FINANCE_LAB_ORDER_CREATED", dentist.email())).isEqualTo(1);
		assertThat(auditCount("FINANCE_LAB_COST_RECORDED", dentist.email())).isEqualTo(1);
		assertThat(auditCount("FINANCE_LAB_PAYMENT_VOIDED", dentist.email())).isEqualTo(1);
	}
}
