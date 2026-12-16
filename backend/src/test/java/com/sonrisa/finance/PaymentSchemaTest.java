package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/**
 * Database guarantees of V23: payments, allocations, releases, reversals, refunds and the cash ledger are append-only, exactly one cash
 * movement exists per payment, reversal and refund, allocations belong to the same patient, and neither an order nor a payment can be
 * over-allocated even by a path that skips the application. Checked directly in SQL. Synthetic data only.
 */
class PaymentSchemaTest extends PaymentTestSupport {

	private UUID user;

	private UUID user() {
		if (user == null) {
			user = users.findByEmail(createUser("ADMIN")).orElseThrow().id();
		}
		return user;
	}

	private UUID methodRow(boolean requiresReference, boolean active) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO payment_method (id, code, label, requires_reference, active, created_by) VALUES (:id, :c, :l, :r, :a, :u)")
				.param("id", id).param("c", "M_" + id.toString().substring(0, 8).toUpperCase()).param("l", "Medio " + id)
				.param("r", requiresReference).param("a", active).param("u", user()).update();
		return id;
	}

	private UUID orderRow(UUID patient, String amount) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO work_order (id, patient_id, description, idempotency_key, created_by) VALUES (:id, :p, 'Trabajo sintetico', :k, :u)")
				.param("id", id).param("p", patient).param("k", "k-" + id).param("u", user()).update();
		jdbc.sql("""
				INSERT INTO work_order_item (id, order_id, seq, description, quantity, unit_amount, price_source, custom_reason)
				VALUES (:id, :o, 1, 'Item sintetico', 1, :a::numeric, 'CUSTOM', 'Precio sintetico')""")
				.param("id", UUID.randomUUID()).param("o", id).param("a", amount).update();
		return id;
	}

	/** Payment and its single cash movement in ONE statement (the deferred guard is checked when the statement commits). */
	private UUID paymentRow(UUID patient, UUID method, String amount) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				WITH p AS (INSERT INTO payment (id, patient_id, amount, paid_at, method_id, received_by, idempotency_key)
				           VALUES (:id, :p, :a::numeric, now(), :m, :u, :k) RETURNING id, amount, method_id, paid_at, received_by)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'IN', 'PAYMENT', id, amount, method_id, paid_at, received_by FROM p""")
				.param("id", id).param("p", patient).param("a", amount).param("m", method).param("u", user()).param("k", "k-" + id).update();
		return id;
	}

	private UUID allocationRow(UUID payment, UUID order, UUID patient, String amount) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO payment_allocation (id, payment_id, order_id, patient_id, amount, created_by) VALUES (:id, :pay, :o, :p, :a::numeric, :u)")
				.param("id", id).param("pay", payment).param("o", order).param("p", patient).param("a", amount).param("u", user()).update();
		return id;
	}

	private UUID refundRow(UUID payment, UUID patient, UUID method, String amount) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				WITH r AS (INSERT INTO refund (id, payment_id, patient_id, amount, method_id, reason, refunded_at, actor)
				           VALUES (:id, :pay, :p, :a::numeric, :m, 'Devolucion sintetica', now(), :u) RETURNING id, amount, method_id, refunded_at, actor)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'OUT', 'REFUND', id, amount, method_id, refunded_at, actor FROM r""")
				.param("id", id).param("pay", payment).param("p", patient).param("a", amount).param("m", method).param("u", user()).update();
		return id;
	}

	private UUID reversalRow(UUID payment) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				WITH r AS (INSERT INTO payment_reversal (id, payment_id, reason, actor) VALUES (:id, :pay, 'Motivo sintetico', :u) RETURNING id, payment_id, actor)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'OUT', 'PAYMENT_REVERSAL', r.id, p.amount, p.method_id, now(), r.actor FROM r JOIN payment p ON p.id = r.payment_id""")
				.param("id", id).param("pay", payment).param("u", user()).update();
		return id;
	}

	private void rejected(String sql) {
		assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql).isInstanceOf(DataAccessException.class);
	}

	// ---- immutability ------------------------------------------------------------------------------------------------

	@Test
	void paymentsAllocationsReleasesReversalsRefundsAndCashMovementsAreNeverUpdatedDeletedOrTruncated() {
		UUID patient = patient();
		UUID method = methodRow(false, true);
		UUID order = orderRow(patient, "500");
		UUID payment = paymentRow(patient, method, "300");
		UUID allocation = allocationRow(payment, order, patient, "100");
		UUID release = UUID.randomUUID();
		jdbc.sql("INSERT INTO payment_allocation_release (id, allocation_id, reason, actor) VALUES (:id, :a, 'Liberar', :u)")
				.param("id", release).param("a", allocation).param("u", user()).update();
		UUID refund = refundRow(payment, patient, method, "50");
		UUID reversed = paymentRow(patient, method, "70");
		UUID reversal = reversalRow(reversed);
		UUID cash = jdbc.sql("SELECT id FROM cash_movement WHERE origin_id = :o").param("o", payment).query(UUID.class).single();

		for (String statement : List.of(
				"UPDATE payment SET amount = 1 WHERE id = '" + payment + "'", "DELETE FROM payment WHERE id = '" + payment + "'",
				"UPDATE payment_allocation SET amount = 1 WHERE id = '" + allocation + "'", "DELETE FROM payment_allocation WHERE id = '" + allocation + "'",
				"UPDATE payment_allocation_release SET reason = 'x' WHERE id = '" + release + "'", "DELETE FROM payment_allocation_release WHERE id = '" + release + "'",
				"UPDATE payment_reversal SET reason = 'x' WHERE id = '" + reversal + "'", "DELETE FROM payment_reversal WHERE id = '" + reversal + "'",
				"UPDATE refund SET amount = 1 WHERE id = '" + refund + "'", "DELETE FROM refund WHERE id = '" + refund + "'",
				"UPDATE cash_movement SET amount = 1 WHERE id = '" + cash + "'", "DELETE FROM cash_movement WHERE id = '" + cash + "'",
				"TRUNCATE payment", "TRUNCATE payment_allocation", "TRUNCATE payment_allocation_release", "TRUNCATE payment_reversal",
				"TRUNCATE refund", "TRUNCATE cash_movement")) {
			rejected(statement);
		}
		assertThat(count("SELECT count(*) FROM payment WHERE id = '" + payment + "' AND amount = 300")).isEqualTo(1);
		// the payment method is the only mutable table: it is activated and edited, never deleted by the application
		jdbc.sql("UPDATE payment_method SET active = false, label = 'Renombrado ' || id WHERE id = :id").param("id", method).update();
		assertThat(count("SELECT count(*) FROM payment_method WHERE id = '" + method + "' AND NOT active")).isEqualTo(1);
		rejected("DELETE FROM payment_method WHERE id = '" + method + "'");
	}

	/**
	 * The tests connect as the owner, so the effective privileges of the application role cannot be probed here: the explicit GRANT
	 * statements of the migration are checked instead (least privilege: the immutable tables are only read and inserted).
	 */
	@Test
	void theMigrationGrantsTheApplicationRoleOnlyReadAndInsertOnTheImmutableTables() throws Exception {
		List<String> grants = java.nio.file.Files.readAllLines(java.nio.file.Path.of("src/main/resources/db/migration/V23__payments.sql")).stream()
				.filter(line -> line.startsWith("GRANT ")).toList();
		assertThat(grants).hasSize(4);
		for (String grant : grants) {
			assertThat(grant).contains("${app_role}").doesNotContain("DELETE", "TRUNCATE", "ALL", "REFERENCES", "TRIGGER");
			if (grant.contains(" payment, ") || grant.contains("cash_movement") || grant.contains("refund")) {
				assertThat(grant).startsWith("GRANT SELECT, INSERT ON ").doesNotContain("UPDATE");
			}
			if (grant.contains("_v ")) {
				assertThat(grant).startsWith("GRANT SELECT ON ").doesNotContain("INSERT").doesNotContain("UPDATE");
			}
		}
		assertThat(grants.stream().filter(g -> g.contains("UPDATE")).toList()).hasSize(1).allMatch(g -> g.contains("ON payment_method TO"));
	}

	// ---- one cash movement per origin ---------------------------------------------------------------------------------

	@Test
	void everyPaymentReversalAndRefundNeedsExactlyOneMatchingCashMovement() {
		UUID patient = patient();
		UUID method = methodRow(false, true);
		// a payment alone (no cash movement) cannot be committed
		rejected("INSERT INTO payment (id, patient_id, amount, paid_at, method_id, received_by, idempotency_key) VALUES ('" + UUID.randomUUID() + "', '"
				+ patient + "', 10, now(), '" + method + "', '" + user() + "', 'k-" + UUID.randomUUID() + "')");
		// a cash movement with another amount or direction does not satisfy the guard
		UUID id = UUID.randomUUID();
		rejected("""
				WITH p AS (INSERT INTO payment (id, patient_id, amount, paid_at, method_id, received_by, idempotency_key)
				           VALUES ('%s', '%s', 10, now(), '%s', '%s', 'k-%s') RETURNING id)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'IN', 'PAYMENT', id, 9, '%s', now(), '%s' FROM p""".formatted(id, patient, method, user(), id, method, user()));
		rejected("""
				WITH p AS (INSERT INTO payment (id, patient_id, amount, paid_at, method_id, received_by, idempotency_key)
				           VALUES ('%s', '%s', 10, now(), '%s', '%s', 'k-%s') RETURNING id)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'OUT', 'PAYMENT', id, 10, '%s', now(), '%s' FROM p""".formatted(id, patient, method, user(), id, method, user()));
		assertThat(count("SELECT count(*) FROM payment WHERE id = '" + id + "'")).isZero();
		UUID payment = paymentRow(patient, method, "10");
		// a second movement for the same origin violates UNIQUE (origin_type, origin_id)
		rejected("INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by) VALUES (gen_random_uuid(), 'IN', 'PAYMENT', '"
				+ payment + "', 10, '" + method + "', now(), '" + user() + "')");
		assertThat(count("SELECT count(*) FROM cash_movement WHERE origin_type = 'PAYMENT' AND origin_id = '" + payment + "'")).isEqualTo(1);
		// a reversal and a refund without their movement are rejected too
		rejected("INSERT INTO payment_reversal (id, payment_id, reason, actor) VALUES (gen_random_uuid(), '" + payment + "', 'x', '" + user() + "')");
		UUID other = paymentRow(patient, method, "40");
		rejected("INSERT INTO refund (id, payment_id, patient_id, amount, method_id, reason, refunded_at, actor) VALUES (gen_random_uuid(), '" + other + "', '"
				+ patient + "', 5, '" + method + "', 'x', now(), '" + user() + "')");
		assertThat(count("SELECT count(*) FROM payment_reversal WHERE payment_id = '" + payment + "'")).isZero();
		assertThat(count("SELECT count(*) FROM refund WHERE payment_id = '" + other + "'")).isZero();
	}

	// ---- same patient, no over-allocation -----------------------------------------------------------------------------

	@Test
	void anAllocationNeverCrossesPatientsAndNeverExceedsThePaymentOrTheOrder() {
		UUID patient = patient();
		UUID stranger = patient();
		UUID method = methodRow(false, true);
		UUID order = orderRow(patient, "300");
		UUID foreignOrder = orderRow(stranger, "300");
		UUID payment = paymentRow(patient, method, "250");
		// the order and the payment must belong to the patient of the allocation
		assertThatThrownBy(() -> allocationRow(payment, foreignOrder, patient, "10")).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> allocationRow(payment, foreignOrder, stranger, "10")).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> allocationRow(payment, order, patient, "250.01")).as("more than the payment").isInstanceOf(DataAccessException.class);
		allocationRow(payment, order, patient, "250");
		assertThatThrownBy(() -> allocationRow(payment, order, patient, "0.01")).as("payment fully allocated").isInstanceOf(DataAccessException.class);
		UUID second = paymentRow(patient, method, "100");
		assertThatThrownBy(() -> allocationRow(second, order, patient, "50.01")).as("more than the order (300)").isInstanceOf(DataAccessException.class);
		allocationRow(second, order, patient, "50");
		assertThatThrownBy(() -> allocationRow(second, order, patient, "0.01")).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO payment_allocation (id, payment_id, order_id, patient_id, amount, created_by) VALUES (gen_random_uuid(), :p, :o, :pt, 0, :u)")
				.param("p", second).param("o", order).param("pt", patient).param("u", user()).update()).isInstanceOf(DataAccessException.class);
		assertThat(count("SELECT count(*) FROM payment_allocation WHERE order_id = '" + order + "'")).isEqualTo(2);
		assertThat(count("SELECT count(*) FROM work_order_balance_v WHERE order_id = '" + order + "' AND outstanding_amount = 0 AND applied_amount = 300")).isEqualTo(1);
	}

	@Test
	void aReversedPaymentAndACancelledOrderReceiveNoAllocationAndRefundsOnlyTakeUnappliedMoney() {
		UUID patient = patient();
		UUID method = methodRow(false, true);
		UUID order = orderRow(patient, "300");
		UUID cancelledOrder = orderRow(patient, "300");
		jdbc.sql("UPDATE work_order SET status = 'CANCELADA' WHERE id = :id").param("id", cancelledOrder).update();
		UUID reversed = paymentRow(patient, method, "100");
		reversalRow(reversed);
		assertThatThrownBy(() -> allocationRow(reversed, order, patient, "10")).isInstanceOf(DataAccessException.class);
		UUID payment = paymentRow(patient, method, "100");
		assertThatThrownBy(() -> allocationRow(payment, cancelledOrder, patient, "10")).isInstanceOf(DataAccessException.class);
		// refund guard: unapplied only
		allocationRow(payment, order, patient, "60");
		assertThatThrownBy(() -> refundRow(payment, patient, method, "40.01")).isInstanceOf(DataAccessException.class);
		refundRow(payment, patient, method, "40");
		assertThatThrownBy(() -> refundRow(payment, patient, method, "0.01")).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> refundRow(reversed, patient, method, "1")).as("reversed payment").isInstanceOf(DataAccessException.class);
		// a payment with refunds cannot be reversed
		assertThatThrownBy(() -> reversalRow(payment)).isInstanceOf(DataAccessException.class);
		assertThat(count("SELECT count(*) FROM payment_balance_v WHERE payment_id = '" + payment + "' AND applied = 60 AND refunded = 40 AND unapplied = 0")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM payment_balance_v WHERE payment_id = '" + reversed + "' AND reversed AND unapplied = 0")).isEqualTo(1);
	}

	@Test
	void theRulesOfTheRowItselfAreConstrained() {
		UUID patient = patient();
		UUID method = methodRow(false, true);
		UUID requiring = methodRow(true, true);
		UUID inactive = methodRow(false, false);
		String base = "INSERT INTO payment (id, patient_id, amount, paid_at, method_id, received_by, idempotency_key%s) VALUES (gen_random_uuid(), '" + patient
				+ "', %s, %s, '%s', '" + user() + "', 'k-" + UUID.randomUUID() + "'%s)";
		rejected(base.formatted("", "0", "now()", method, ""));
		rejected(base.formatted("", "-1", "now()", method, ""));
		rejected(base.formatted("", "5", "now() + interval '1 day'", method, ""));
		rejected(base.formatted("", "5", "now()", inactive, ""));
		rejected(base.formatted("", "5", "now()", requiring, ""));
		rejected(base.formatted(", payer_type", "5", "now()", method, ", 'OTHER'"));
		rejected(base.formatted(", payer_type", "5", "now()", method, ", 'ALGUIEN'"));
		rejected(base.formatted(", source", "5", "now()", method, ", 'IMPORTED'"));
		rejected("INSERT INTO payment_method (id, code, label, created_by) VALUES (gen_random_uuid(), 'x', 'Malo', '" + user() + "')");
		rejected("INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, occurred_at, created_by) VALUES (gen_random_uuid(), 'SIDEWAYS', 'PAYMENT', gen_random_uuid(), 1, now(), '" + user() + "')");
		rejected("INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, occurred_at, created_by) VALUES (gen_random_uuid(), 'IN', 'SALE', gen_random_uuid(), 1, now(), '" + user() + "')");
		// the idempotency key is unique per patient
		UUID payment = paymentRow(patient, method, "5");
		String key = jdbc.sql("SELECT idempotency_key FROM payment WHERE id = :id").param("id", payment).query(String.class).single();
		rejected("INSERT INTO payment (id, patient_id, amount, paid_at, method_id, received_by, idempotency_key) VALUES (gen_random_uuid(), '" + patient + "', 5, now(), '"
				+ method + "', '" + user() + "', '" + key + "')");
		assertThat(jdbc.sql("SELECT number FROM payment WHERE id = :id").param("id", payment).query(String.class).single()).matches("RC-\\d{6}");
	}

	// ---- the database alone stops the over-allocation under concurrency -----------------------------------------------

	@Test
	void twoConcurrentInsertsThatTogetherExceedTheOrderAreNotBothAcceptedEvenWithoutTheApplicationLock() throws Exception {
		UUID patient = patient();
		UUID method = methodRow(false, true);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 5; round++) {
				UUID order = orderRow(patient, "300");
				UUID first = paymentRow(patient, method, "300");
				UUID second = paymentRow(patient, method, "300");
				CountDownLatch start = new CountDownLatch(1);
				List<Future<Boolean>> results = new ArrayList<>();
				for (UUID payment : List.of(first, second)) {
					results.add(pool.submit(() -> {
						start.await();
						try {
							allocationRow(payment, order, patient, "300");
							return true;
						}
						catch (DataAccessException ex) {
							return false;
						}
					}));
				}
				start.countDown();
				int accepted = 0;
				for (Future<Boolean> result : results) {
					accepted += result.get() ? 1 : 0;
				}
				assertThat(accepted).as("round " + round).isEqualTo(1);
				assertThat(count("SELECT count(*) FROM work_order_balance_v WHERE order_id = '" + order + "' AND applied_amount = 300 AND outstanding_amount = 0")).isEqualTo(1);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void twoConcurrentAllocationsOfOnePaymentToDifferentOrdersAreNotBothAccepted() throws Exception {
		UUID patient = patient();
		UUID method = methodRow(false, true);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 5; round++) {
				UUID orderA = orderRow(patient, "300");
				UUID orderB = orderRow(patient, "300");
				UUID payment = paymentRow(patient, method, "300");
				CountDownLatch start = new CountDownLatch(1);
				List<Future<Boolean>> results = new ArrayList<>();
				for (UUID order : List.of(orderA, orderB)) {
					results.add(pool.submit(() -> {
						start.await();
						try {
							allocationRow(payment, order, patient, "300");
							return true;
						}
						catch (DataAccessException ex) {
							return false;
						}
					}));
				}
				start.countDown();
				int accepted = 0;
				for (Future<Boolean> result : results) {
					accepted += result.get() ? 1 : 0;
				}
				assertThat(accepted).as("round " + round).isEqualTo(1);
				assertThat(count("SELECT count(*) FROM payment_balance_v WHERE payment_id = '" + payment + "' AND applied = 300 AND unapplied = 0")).isEqualTo(1);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}
}
