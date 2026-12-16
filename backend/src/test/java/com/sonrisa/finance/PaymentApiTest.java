package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import com.sonrisa.finance.payments.application.PaymentService;
import com.sonrisa.finance.shared.FinanceSettings;

import tools.jackson.databind.JsonNode;

/**
 * Payments of F2 through the API (RF-099..RF-107, CA-39..CA-43, CA-48, CA-55): independent immutable payments, several per order, one
 * payment distributed over several orders, payer other than the patient, idempotency, possible duplicates, over-payment, concurrency,
 * reversal, release, refund, credit and one cash movement per payment, reversal and refund. Synthetic data only.
 */
class PaymentApiTest extends PaymentTestSupport {

	@Autowired
	private PaymentService paymentService;

	private Object swapped;
	private Object originalSettings;

	@AfterEach
	void restoreSettings() {
		if (swapped != null) {
			ReflectionTestUtils.setField(swapped, "settings", originalSettings);
			swapped = null;
		}
	}

	/** Replaces the settings of the payment service on its target (no extra Spring context); restored after the test. */
	private void creditAllowed(boolean allowed) {
		swapped = AopTestUtils.getUltimateTargetObject(paymentService);
		originalSettings = ReflectionTestUtils.getField(swapped, "settings");
		FinanceSettings custom = mock(FinanceSettings.class);
		when(custom.allowCredit()).thenReturn(allowed);
		when(custom.duplicateWindowMinutes()).thenReturn(10);
		when(custom.amountScale()).thenReturn(2);
		ReflectionTestUtils.setField(swapped, "settings", custom);
	}

	// ---- CA-39 / CA-40: several payments over one order, balance derived ---------------------------------------------

	@Test
	void threePaymentsOf100And50And25OverAnOrderOf300LeaveABalanceOf125AndThreeCashMovements() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);

		JsonNode first = pay(assistant, patient, "100", method, alloc(order, "100"));
		pay(assistant, patient, "50", method, alloc(order, "50"));
		pay(assistant, patient, "25", method, alloc(order, "25"));

		JsonNode balances = balances(dentist, patient);
		assertThat(balances.get("agreed").asString()).isEqualTo("300");
		assertThat(balances.get("received").asString()).isEqualTo("175");
		assertThat(balances.get("applied").asString()).isEqualTo("175");
		assertThat(balances.get("outstanding").asString()).isEqualTo("125");
		assertThat(balances.get("credit").asString()).isEqualTo("0");
		assertThat(balances.get("refunded").asString()).isEqualTo("0");
		assertThat(cashMovements(patient)).isEqualTo(3);
		assertThat(count("SELECT count(*) FROM cash_movement WHERE direction = 'IN' AND origin_type = 'PAYMENT' AND origin_id IN (SELECT id FROM payment WHERE patient_id = '"
				+ patient + "')")).isEqualTo(3);
		assertThat(first.get("number").asString()).matches("RC-\\d{6}");
		assertThat(first.get("status").asString()).isEqualTo("ACTIVE");
		assertThat(first.get("receivedByName").asString()).isNotBlank();
		// the order view shows the real applied amount (integration port of F1)
		JsonNode orderView = json(dentist.client().get("/api/finance/orders/" + order).andExpect(status().isOk()));
		assertThat(orderView.get("appliedAmount").asString()).isEqualTo("175");
		assertThat(orderView.get("outstandingAmount").asString()).isEqualTo("125");
		assertThat(account(dentist, patient).get("orders").get(0).get("outstandingAmount").asString()).isEqualTo("125");
	}

	@Test
	void aPaymentIsDistributedBetweenTwoOrdersAndThePayerMayBeSomeoneElse() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID first = order(dentist, patient, "100");
		UUID second = order(dentist, patient, "200");
		UUID method = method(dentist, false);
		JsonNode payment = json(pay(dentist, patient, "250", method, alloc(first, "100") + "," + alloc(second, "150"), "k-" + UUID.randomUUID(),
				"\"payer\":{\"type\":\"OTHER\",\"name\":\"Pagador Sintetico\",\"document\":\"900\",\"relationship\":\"Familiar\"}")
				.andExpect(status().isCreated()));
		assertThat(payment.get("allocations").size()).isEqualTo(2);
		assertThat(payment.get("applied").asString()).isEqualTo("250");
		assertThat(payment.get("unapplied").asString()).isEqualTo("0");
		assertThat(payment.get("payer").get("type").asString()).isEqualTo("OTHER");
		assertThat(payment.get("payer").get("name").asString()).isEqualTo("Pagador Sintetico");
		assertThat(payment.get("payer").get("relationship").asString()).isEqualTo("Familiar");
		JsonNode balances = balances(dentist, patient);
		assertThat(balances.get("outstanding").asString()).isEqualTo("50");
		assertThat(balances.get("agreed").asString()).isEqualTo("300");
		// one payment, one cash movement (not one per order)
		assertThat(cashMovements(patient)).isEqualTo(1);
		// a payer other than the patient needs at least a name
		pay(dentist, patient, "10", method, alloc(second, "10"), "k-" + UUID.randomUUID(), "\"payer\":{\"type\":\"OTHER\"}")
				.andExpect(status().isUnprocessableEntity());
	}

	// ---- idempotency and possible duplicates (RF-104) ---------------------------------------------------------------

	@Test
	void repeatingTheIdempotencyKeyReturnsTheSamePaymentWithoutDuplicatingIt() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		String key = "k-" + UUID.randomUUID();
		JsonNode first = json(pay(dentist, patient, "100", method, alloc(order, "100"), key, null).andExpect(status().isCreated()));
		JsonNode again = json(pay(dentist, patient, "100", method, alloc(order, "100"), key, null).andExpect(status().isOk()));
		assertThat(again.get("id").asString()).isEqualTo(first.get("id").asString());
		assertThat(again.get("number").asString()).isEqualTo(first.get("number").asString());
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(1);
		assertThat(cashMovements(patient)).isEqualTo(1);
		assertThat(balances(dentist, patient).get("outstanding").asString()).isEqualTo("200");
	}

	@Test
	void aSimilarPaymentInsideTheWindowIsAPossibleDuplicateUntilTheUserConfirmsIt() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		pay(dentist, patient, "100", method, alloc(order, "100"), "k-" + UUID.randomUUID(), null).andExpect(status().isCreated());
		pay(dentist, patient, "100", method, alloc(order, "100"), "k-" + UUID.randomUUID(), null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("POSSIBLE_DUPLICATE"));
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_PAYMENT_RECORDED' AND outcome = 'FAILURE' AND details->>'patientId' = '"
				+ patient + "' AND details->>'code' = 'POSSIBLE_DUPLICATE'")).isEqualTo(1);
		pay(dentist, patient, "100", method, alloc(order, "100"), "k-" + UUID.randomUUID(), "\"confirmPossibleDuplicate\":true")
				.andExpect(status().isCreated());
		assertThat(balances(dentist, patient).get("outstanding").asString()).isEqualTo("100");
	}

	// ---- CA-41 / CA-55: no over-allocation, real concurrency ------------------------------------------------------------

	@Test
	void anAllocationAboveTheOutstandingBalanceIsRejectedWithOverpaymentAndLeavesNothing() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		pay(dentist, patient, "200", method, alloc(order, "200"));
		pay(dentist, patient, "150", method, alloc(order, "150"), "k-" + UUID.randomUUID(), "\"confirmPossibleDuplicate\":true")
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OVERPAYMENT"));
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(1);
		assertThat(cashMovements(patient)).isEqualTo(1);
		assertThat(balances(dentist, patient).get("outstanding").asString()).isEqualTo("100");
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_PAYMENT_RECORDED' AND outcome = 'FAILURE' AND details->>'patientId' = '"
				+ patient + "' AND details->>'code' = 'OVERPAYMENT'")).isEqualTo(1);
		// exactly the outstanding balance is accepted
		pay(dentist, patient, "100", method, alloc(order, "100"));
		assertThat(balances(dentist, patient).get("outstanding").asString()).isEqualTo("0");
	}

	@Test
	void twoSimultaneousPaymentsOfTheFullBalanceAreNotBothAccepted() throws Exception {
		Actor first = actor("DENTIST");
		Actor second = actor("ADMIN");
		UUID method = method(first, false);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 5; round++) {
				UUID patient = patient();
				UUID order = order(first, patient, "300");
				CountDownLatch start = new CountDownLatch(1);
				List<Future<Integer>> results = new ArrayList<>();
				for (Actor who : List.of(first, second)) {
					Callable<Integer> task = () -> {
						start.await();
						return pay(who, patient, "300", method, alloc(order, "300"), "k-" + UUID.randomUUID(),
								"\"confirmPossibleDuplicate\":true").andReturn().getResponse().getStatus();
					};
					results.add(pool.submit(task));
				}
				start.countDown();
				List<Integer> statuses = new ArrayList<>();
				for (Future<Integer> result : results) {
					statuses.add(result.get());
				}
				assertThat(statuses).as("round " + round).containsExactlyInAnyOrder(201, 409);
				assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(1);
				assertThat(cashMovements(patient)).isEqualTo(1);
				assertThat(balances(first, patient).get("outstanding").asString()).isEqualTo("0");
				assertThat(count("SELECT count(*) FROM work_order_balance_v WHERE order_id = '" + order + "' AND applied_amount > agreed_amount")).isZero();
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void twoSimultaneousRequestsWithTheSameIdempotencyKeyCreateOnePayment() throws Exception {
		Actor first = actor("DENTIST");
		Actor second = actor("ADMIN");
		UUID patient = patient();
		UUID order = order(first, patient, "300");
		UUID method = method(first, false);
		String key = "k-" + UUID.randomUUID();
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Integer>> results = new ArrayList<>();
			for (Actor who : List.of(first, second)) {
				results.add(pool.submit((Callable<Integer>) () -> {
					start.await();
					return pay(who, patient, "100", method, alloc(order, "100"), key, null).andReturn().getResponse().getStatus();
				}));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> result : results) {
				statuses.add(result.get());
			}
			assertThat(statuses).containsExactlyInAnyOrder(201, 200);
			assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isEqualTo(1);
			assertThat(cashMovements(patient)).isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
	}

	// ---- CA-42: reversal keeps the original ----------------------------------------------------------------------------

	@Test
	void reversingAPaymentKeepsItVisibleRaisesTheBalanceTo175AndAddsAnOutgoingCashMovement() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		pay(dentist, patient, "100", method, alloc(order, "100"));
		JsonNode fifty = pay(dentist, patient, "50", method, alloc(order, "50"));
		pay(dentist, patient, "25", method, alloc(order, "25"));
		String id = fifty.get("id").asString();

		assistant.client().post("/api/finance/payments/" + id + "/reverse", "{\"reason\":\"Error de digitacion\"}").andExpect(status().isForbidden());
		JsonNode reversed = json(dentist.client().post("/api/finance/payments/" + id + "/reverse", "{\"reason\":\"Error de digitacion\"}")
				.andExpect(status().isOk()));
		assertThat(reversed.get("status").asString()).isEqualTo("REVERSED");
		assertThat(reversed.get("amount").asString()).isEqualTo("50");
		assertThat(reversed.get("reversal").get("reason").asString()).isEqualTo("Error de digitacion");
		assertThat(reversed.get("reversal").get("actorName").asString()).isNotBlank();
		assertThat(reversed.get("unapplied").asString()).isEqualTo("0");

		JsonNode balances = balances(dentist, patient);
		assertThat(balances.get("outstanding").asString()).isEqualTo("175");
		assertThat(balances.get("received").asString()).isEqualTo("125");
		assertThat(balances.get("credit").asString()).isEqualTo("0");
		// the original is still there, visible, with its allocation
		assertThat(account(dentist, patient).get("payments").size()).isEqualTo(3);
		assertThat(count("SELECT count(*) FROM payment WHERE id = '" + id + "'")).isEqualTo(1);
		assertThat(json(dentist.client().get("/api/finance/payments/" + id)).get("status").asString()).isEqualTo("REVERSED");
		assertThat(cashMovements(patient)).isEqualTo(4);
		assertThat(count("SELECT count(*) FROM cash_movement c JOIN payment_reversal r ON r.id = c.origin_id WHERE c.origin_type = 'PAYMENT_REVERSAL' AND c.direction = 'OUT' AND c.amount = 50 AND r.payment_id = '"
				+ id + "'")).isEqualTo(1);
		// a payment is reversed once, and a reversed payment cannot be allocated
		dentist.client().post("/api/finance/payments/" + id + "/reverse", "{\"reason\":\"Otra vez\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ALREADY_REVERSED"));
		dentist.client().post("/api/finance/payments/" + id + "/allocations", "{\"allocations\":[" + alloc(order, "10") + "]}")
				.andExpect(status().isConflict());
		dentist.client().post("/api/finance/payments/" + id + "/reverse", "{\"reason\":\" \"}").andExpect(status().isUnprocessableEntity());
	}

	@Test
	void releasingAnAllocationReturnsTheMoneyToThePaymentAndItCanBeAppliedAgain() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID other = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		JsonNode payment = pay(dentist, patient, "300", method, alloc(order, "300"));
		String id = payment.get("id").asString();
		String allocation = payment.get("allocations").get(0).get("id").asString();

		JsonNode released = json(dentist.client().post("/api/finance/payments/" + id + "/allocations/" + allocation + "/release",
				"{\"reason\":\"Se aplico a la orden equivocada\"}").andExpect(status().isOk()));
		assertThat(released.get("unapplied").asString()).isEqualTo("300");
		assertThat(released.get("allocations").get(0).get("released").asBoolean()).isTrue();
		JsonNode balances = balances(dentist, patient);
		assertThat(balances.get("credit").asString()).isEqualTo("300");
		assertThat(balances.get("outstanding").asString()).isEqualTo("600");
		// nothing was deleted: the allocation row is still there and the release is a row of its own
		assertThat(count("SELECT count(*) FROM payment_allocation WHERE id = '" + allocation + "'")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM payment_allocation_release WHERE allocation_id = '" + allocation + "'")).isEqualTo(1);
		dentist.client().post("/api/finance/payments/" + id + "/allocations/" + allocation + "/release", "{\"reason\":\"Otra vez\"}")
				.andExpect(status().isConflict());
		// the credit is applied to the right order
		JsonNode applied = json(dentist.client().post("/api/finance/payments/" + id + "/allocations", "{\"allocations\":[" + alloc(other, "300") + "]}")
				.andExpect(status().isOk()));
		assertThat(applied.get("unapplied").asString()).isEqualTo("0");
		assertThat(balances(dentist, patient).get("outstanding").asString()).isEqualTo("300");
		// more than the unapplied money is rejected
		dentist.client().post("/api/finance/payments/" + id + "/allocations", "{\"allocations\":[" + alloc(order, "1") + "]}")
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_UNAPPLIED_EXCEEDED"));
		// no money movement for release or re-application: still one cash movement
		assertThat(cashMovements(patient)).isEqualTo(1);
	}

	// ---- RF-103: refunds of money that is not applied -----------------------------------------------------------------

	@Test
	void onlyMoneyThatIsNotAppliedCanBeRefundedAndEachRefundIsOneOutgoingCashMovement() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		JsonNode payment = pay(dentist, patient, "300", method, alloc(order, "300"));
		String id = payment.get("id").asString();
		String refund = "{\"paymentId\":\"" + id + "\",\"amount\":\"100\",\"methodId\":\"" + method + "\",\"reason\":\"Devolucion sintetica\"}";

		assistant.client().post("/api/finance/refunds", refund).andExpect(status().isForbidden());
		dentist.client().post("/api/finance/refunds", refund).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_UNAPPLIED"));
		assertThat(count("SELECT count(*) FROM refund WHERE payment_id = '" + id + "'")).isZero();
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_REFUND_RECORDED' AND outcome = 'FAILURE' AND details->>'paymentId' = '"
				+ id + "'")).isEqualTo(1);

		// to refund applied money the allocation is released first
		dentist.client().post("/api/finance/payments/" + id + "/allocations/" + payment.get("allocations").get(0).get("id").asString() + "/release",
				"{\"reason\":\"Cambio de plan\"}").andExpect(status().isOk());
		JsonNode refunded = json(dentist.client().post("/api/finance/refunds", refund).andExpect(status().isCreated()));
		assertThat(refunded.get("refunded").asString()).isEqualTo("100");
		assertThat(refunded.get("unapplied").asString()).isEqualTo("200");
		assertThat(cashMovements(patient)).isEqualTo(2);
		assertThat(count("SELECT count(*) FROM cash_movement c JOIN refund r ON r.id = c.origin_id WHERE c.origin_type = 'REFUND' AND c.direction = 'OUT' AND r.payment_id = '"
				+ id + "' AND c.amount = 100")).isEqualTo(1);
		JsonNode balances = balances(dentist, patient);
		assertThat(balances.get("refunded").asString()).isEqualTo("100");
		assertThat(balances.get("credit").asString()).isEqualTo("200");
		// more than what is left, and a payment with refunds cannot be reversed
		dentist.client().post("/api/finance/refunds", refund.replace("\"100\"", "\"250\"")).andExpect(status().isConflict());
		dentist.client().post("/api/finance/payments/" + id + "/reverse", "{\"reason\":\"Anular\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("HAS_REFUNDS"));
		dentist.client().post("/api/finance/refunds", refund.replace("\"reason\":\"Devolucion sintetica\"", "\"reason\":\" \""))
				.andExpect(status().isUnprocessableEntity());
	}

	// ---- P-27: credit (allow-credit) ------------------------------------------------------------------------------------

	@Test
	void withoutAllowCreditAPaymentMustBeFullyAllocated() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		pay(dentist, patient, "500", method, alloc(order, "300"), "k-" + UUID.randomUUID(), null).andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("El pago debe asignarse por completo")));
		pay(dentist, patient, "100", method, "", "k-" + UUID.randomUUID(), null).andExpect(status().isUnprocessableEntity());
		pay(dentist, patient, "400", method, alloc(order, "300") + "," + alloc(order, "100"), "k-" + UUID.randomUUID(), null)
				.andExpect(status().isUnprocessableEntity());
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isZero();
	}

	@Test
	void withAllowCreditTheRestStaysAsExplicitCreditThatCanBeAppliedLater() throws Exception {
		creditAllowed(true);
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID later = order(dentist, patient, "150");
		UUID method = method(dentist, false);
		JsonNode payment = pay(dentist, patient, "500", method, alloc(order, "300"));
		assertThat(payment.get("unapplied").asString()).isEqualTo("200");
		assertThat(balances(dentist, patient).get("credit").asString()).isEqualTo("200");
		// a payment with no allocation at all is pure credit
		JsonNode pure = pay(dentist, patient, "50", method, "");
		assertThat(pure.get("unapplied").asString()).isEqualTo("50");
		assertThat(balances(dentist, patient).get("credit").asString()).isEqualTo("250");
		dentist.client().post("/api/finance/payments/" + payment.get("id").asString() + "/allocations", "{\"allocations\":[" + alloc(later, "150") + "]}")
				.andExpect(status().isOk());
		JsonNode balances = balances(dentist, patient);
		assertThat(balances.get("credit").asString()).isEqualTo("100");
		assertThat(balances.get("outstanding").asString()).isEqualTo("0");
		assertThat(balances.get("received").asString()).isEqualTo("550");
	}

	// ---- RF-096: cancelling an order with applied payments ---------------------------------------------------------------

	@Test
	void cancellingAnOrderWithPaymentsNeedsADispositionAndEachOneDoesWhatItSays() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID method = method(dentist, false);
		for (String disposition : List.of("CREDIT", "REFUND", "RETAIN")) {
			UUID patient = patient();
			UUID order = order(dentist, patient, "300");
			JsonNode payment = pay(dentist, patient, "200", method, alloc(order, "200"));
			String id = payment.get("id").asString();
			dentist.client().post("/api/finance/orders/" + order + "/cancel", "{\"reason\":\"Cancelada\"}").andExpect(status().isUnprocessableEntity())
					.andExpect(jsonPath("$.code").value("PAYMENTS_DISPOSITION_REQUIRED"));
			JsonNode cancelled = json(dentist.client().post("/api/finance/orders/" + order + "/cancel",
					"{\"reason\":\"Cancelada\",\"paymentsDisposition\":\"" + disposition + "\"}").andExpect(status().isOk()));
			assertThat(cancelled.get("status").asString()).isEqualTo("CANCELADA");
			JsonNode after = json(dentist.client().get("/api/finance/payments/" + id));
			JsonNode balances = balances(dentist, patient);
			switch (disposition) {
				case "CREDIT" -> {
					assertThat(cancelled.get("appliedAmount").asString()).isEqualTo("0");
					assertThat(after.get("unapplied").asString()).isEqualTo("200");
					assertThat(balances.get("credit").asString()).isEqualTo("200");
					assertThat(cashMovements(patient)).isEqualTo(1);
				}
				case "REFUND" -> {
					assertThat(cancelled.get("appliedAmount").asString()).isEqualTo("0");
					assertThat(after.get("refunded").asString()).isEqualTo("200");
					assertThat(after.get("unapplied").asString()).isEqualTo("0");
					assertThat(balances.get("refunded").asString()).isEqualTo("200");
					assertThat(cashMovements(patient)).as("payment + refund").isEqualTo(2);
					assertThat(count("SELECT count(*) FROM refund WHERE payment_id = '" + id + "' AND amount = 200")).isEqualTo(1);
				}
				default -> {
					assertThat(cancelled.get("appliedAmount").asString()).isEqualTo("200");
					assertThat(after.get("applied").asString()).isEqualTo("200");
					assertThat(balances.get("credit").asString()).isEqualTo("0");
					assertThat(balances.get("received").asString()).isEqualTo("200");
					assertThat(cashMovements(patient)).isEqualTo(1);
				}
			}
			// a cancelled order never receives payments again
			pay(dentist, patient, "10", method, alloc(order, "10"), "k-" + UUID.randomUUID(), "\"confirmPossibleDuplicate\":true")
					.andExpect(status().isConflict());
		}
	}

	@Test
	void anAssistantCannotCancelAnOrderWithPayments() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		pay(assistant, patient, "100", method, alloc(order, "100"));
		assistant.client().post("/api/finance/orders/" + order + "/cancel", "{\"reason\":\"x\",\"paymentsDisposition\":\"REFUND\"}")
				.andExpect(status().isForbidden());
		assertThat(json(dentist.client().get("/api/finance/orders/" + order)).get("status").asString()).isEqualTo("CREADA");
	}

	// ---- RF-130: verify balances ---------------------------------------------------------------------------------------

	@Test
	void verifyBalancesIsEmptyWhenEverythingAddsUpAndReportsALedgerDifference() throws Exception {
		Actor dentist = actor("DENTIST");
		Actor assistant = actor("ASSISTANT");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		pay(dentist, patient, "100", method, alloc(order, "100"));
		pay(dentist, patient, "50", method, alloc(order, "50"));
		assistant.client().get("/api/finance/verify-balances?patientId=" + patient).andExpect(status().isForbidden());
		dentist.client().get("/api/finance/verify-balances?patientId=" + UUID.randomUUID()).andExpect(status().isNotFound());
		JsonNode clean = json(dentist.client().get("/api/finance/verify-balances?patientId=" + patient).andExpect(status().isOk()));
		assertThat(clean.isArray()).isTrue();
		assertThat(clean.size()).isZero();
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_BALANCES_VERIFIED' AND details->>'patientId' = '" + patient + "'")).isEqualTo(1);

		// corrupt the ledger behind the application (the guard is lifted only for this synthetic patient) and verify again
		jdbc.sql("ALTER TABLE cash_movement DISABLE TRIGGER cash_movement_append_only_trg").update();
		try {
			jdbc.sql("DELETE FROM cash_movement WHERE origin_type = 'PAYMENT' AND origin_id IN (SELECT id FROM payment WHERE patient_id = :p AND amount = 50)")
					.param("p", patient).update();
		}
		finally {
			jdbc.sql("ALTER TABLE cash_movement ENABLE TRIGGER cash_movement_append_only_trg").update();
		}
		JsonNode broken = json(dentist.client().get("/api/finance/verify-balances?patientId=" + patient).andExpect(status().isOk()));
		List<String> kinds = new ArrayList<>();
		broken.forEach(d -> kinds.add(d.get("kind").asString()));
		assertThat(kinds).contains("CASH_LEDGER_MISMATCH", "CASH_MOVEMENT_COUNT");
		assertThat(broken.get(0).get("patientId").asString()).isEqualTo(patient.toString());
	}

	// ---- receipt, methods, validation ----------------------------------------------------------------------------------

	@Test
	void theReceiptIsInternalNumberedAndHasNoClinicalData() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		JsonNode payment = json(pay(dentist, patient, "120", method, alloc(order, "120"), "k-" + UUID.randomUUID(),
				"\"reference\":\"REF-1\",\"payer\":{\"type\":\"OTHER\",\"name\":\"Pagador Sintetico\"},\"note\":\"Abono\"").andExpect(status().isCreated()));
		JsonNode receipt = json(dentist.client().get("/api/finance/payments/" + payment.get("id").asString() + "/receipt").andExpect(status().isOk()));
		assertThat(receipt.get("number").asString()).isEqualTo(payment.get("number").asString()).matches("RC-\\d{6}");
		assertThat(receipt.get("amount").asString()).isEqualTo("120");
		assertThat(receipt.get("reference").asString()).isEqualTo("REF-1");
		assertThat(receipt.get("payerName").asString()).isEqualTo("Pagador Sintetico");
		assertThat(receipt.get("patientName").asString()).isEqualTo("Paciente Sintetico");
		assertThat(receipt.get("patientDocument").asString()).startsWith("CC ");
		assertThat(receipt.get("allocations").get(0).get("amount").asString()).isEqualTo("120");
		assertThat(receipt.get("status").asString()).isEqualTo("ACTIVE");
		assertThat(receipt.get("notice").asString()).contains("No es un documento fiscal");
		List<String> fields = new ArrayList<>();
		receipt.propertyNames().forEach(fields::add);
		assertThat(fields).doesNotContain("diagnosis", "treatment", "clinical", "note");
		dentist.client().get("/api/finance/payments/" + UUID.randomUUID() + "/receipt").andExpect(status().isNotFound());
	}

	@Test
	void paymentMethodsAreAdministrableInactiveOnesAndMissingReferencesAreRejected() throws Exception {
		Actor admin = actor("ADMIN");
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(admin, true);
		pay(dentist, patient, "10", method, alloc(order, "10"), "k-" + UUID.randomUUID(), null).andExpect(status().isUnprocessableEntity());
		pay(dentist, patient, "10", method, alloc(order, "10"), "k-" + UUID.randomUUID(), "\"reference\":\"R-9\"").andExpect(status().isCreated());
		JsonNode updated = json(admin.client().put("/api/finance/payment-methods/" + method, "{\"label\":\"Medio renombrado " + method + "\",\"requiresReference\":false,\"active\":false}")
				.andExpect(status().isOk()));
		assertThat(updated.get("active").asBoolean()).isFalse();
		pay(dentist, patient, "10", method, alloc(order, "10"), "k-" + UUID.randomUUID(), null).andExpect(status().isUnprocessableEntity());
		admin.client().post("/api/finance/payment-methods", "{\"code\":\"x\",\"label\":\"Malo\"}").andExpect(status().isUnprocessableEntity());
		admin.client().post("/api/finance/payment-methods", "{\"code\":\"OTRO_MEDIO\",\"label\":\"Medio renombrado " + method + "\"}").andExpect(status().isConflict());
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_PAYMENT_METHOD_CHANGED' AND details->>'methodId' = '" + method + "'"))
				.isEqualTo(2);
		// every user with finance:read lists them
		assertThat(json(dentist.client().get("/api/finance/payment-methods")).size()).isGreaterThanOrEqualTo(1);
	}

	@Test
	void invalidPaymentsAreRejectedWith422() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		String k = "k-" + UUID.randomUUID();
		pay(dentist, patient, "0", method, alloc(order, "1"), k, null).andExpect(status().isUnprocessableEntity());
		pay(dentist, patient, "-5", method, alloc(order, "1"), k, null).andExpect(status().isUnprocessableEntity());
		pay(dentist, patient, "10.123", method, alloc(order, "1"), k, null).andExpect(status().isUnprocessableEntity());
		pay(dentist, patient, "10", UUID.randomUUID(), alloc(order, "10"), k, null).andExpect(status().isUnprocessableEntity());
		pay(dentist, patient, "10", method, alloc(order, "10"), " ", null).andExpect(status().isUnprocessableEntity());
		pay(dentist, patient, "10", method, alloc(order, "10"), k, "\"paidAt\":\"2999-01-01T00:00:00Z\"").andExpect(status().isUnprocessableEntity());
		assertThat(count("SELECT count(*) FROM payment WHERE patient_id = '" + patient + "'")).isZero();
		// a decimal amount is accepted and exact
		JsonNode decimal = json(pay(dentist, patient, "10.50", method, alloc(order, "10.50"), k, null).andExpect(status().isCreated()));
		assertThat(decimal.get("amount").asString()).isEqualTo("10.50");
	}

	// ---- S13: audit without sensitive data --------------------------------------------------------------------------------

	@Test
	void everyPaymentOperationIsAuditedWithIdentifiersAndAmountsOnly() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID patient = patient();
		UUID order = order(dentist, patient, "300");
		UUID method = method(dentist, false);
		JsonNode payment = json(pay(dentist, patient, "100", method, alloc(order, "100"), "k-" + UUID.randomUUID(),
				"\"reference\":\"REF-SECRETA\",\"payer\":{\"type\":\"OTHER\",\"name\":\"Nombre Sensible\",\"document\":\"123456789\"},\"note\":\"Nota privada\"")
				.andExpect(status().isCreated()));
		String id = payment.get("id").asString();
		dentist.client().post("/api/finance/payments/" + id + "/reverse", "{\"reason\":\"Motivo privado\"}").andExpect(status().isOk());
		assertThat(auditCount("FINANCE_PAYMENT_RECORDED", dentist.email())).isEqualTo(1);
		assertThat(auditCount("FINANCE_PAYMENT_REVERSED", dentist.email())).isEqualTo(1);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE actor_email = :e AND event_type LIKE 'FINANCE_PAYMENT%'")
				.param("e", dentist.email()).query(String.class).single();
		assertThat(details).contains(id).contains(patient.toString()).contains("\"amount\"");
		assertThat(details).doesNotContain("REF-SECRETA").doesNotContain("Nombre Sensible").doesNotContain("123456789")
				.doesNotContain("Nota privada").doesNotContain("Motivo privado");
	}
}
