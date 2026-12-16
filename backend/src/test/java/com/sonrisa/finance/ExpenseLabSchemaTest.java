package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/**
 * Database guarantees of V24 and V25, checked directly in SQL (a path that skips the application): expenses, voids, attachments, lab jobs,
 * dates, costs, payments, allocations and lab voids are append-only; exactly one cash movement exists per expense, lab payment and void;
 * a lab job is never over-allocated and a payment never goes to another laboratory. Synthetic data only.
 */
class ExpenseLabSchemaTest extends ExpenseLabTestSupport {

	private UUID user;

	private UUID user() {
		if (user == null) {
			user = users.findByEmail(createUser("ADMIN")).orElseThrow().id();
		}
		return user;
	}

	private void rejected(String sql) {
		assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql).isInstanceOf(DataAccessException.class);
	}

	private UUID methodRow() {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO payment_method (id, code, label, created_by) VALUES (:id, :c, :l, :u)")
				.param("id", id).param("c", "M_" + id.toString().substring(0, 8).toUpperCase()).param("l", "Medio " + id).param("u", user()).update();
		return id;
	}

	private UUID categoryRow(boolean active) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO expense_category (id, code, label, active, created_by) VALUES (:id, :c, :l, :a, :u)")
				.param("id", id).param("c", "C_" + id.toString().substring(0, 8).toUpperCase()).param("l", "Categoria " + id).param("a", active)
				.param("u", user()).update();
		return id;
	}

	/** Expense and its single cash movement in ONE statement (the deferred guard is checked when the statement commits). */
	private UUID expenseRow(UUID category, UUID method, String amount, String date) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				WITH e AS (INSERT INTO expense (id, expense_date, concept, category_id, amount, method_id, responsible_name, idempotency_key, created_by)
				           VALUES (:id, :d::date, 'Gasto sintetico', :c, :a::numeric, :m, 'Responsable', :k, :u) RETURNING id, amount, method_id, created_by)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'OUT', 'EXPENSE', id, amount, method_id, now(), created_by FROM e""")
				.param("id", id).param("d", date).param("c", category).param("a", amount).param("m", method).param("k", "k-" + id).param("u", user()).update();
		return id;
	}

	private UUID expenseVoidRow(UUID expense) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				WITH v AS (INSERT INTO expense_void (id, expense_id, reason, actor) VALUES (:id, :e, 'Motivo sintetico', :u) RETURNING id, expense_id, actor)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'IN', 'EXPENSE_VOID', v.id, x.amount, x.method_id, now(), v.actor FROM v JOIN expense x ON x.id = v.expense_id""")
				.param("id", id).param("e", expense).param("u", user()).update();
		return id;
	}

	private UUID laboratoryRow(boolean active) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO laboratory (id, name, active, created_by) VALUES (:id, :n, :a, :u)").param("id", id).param("n", "Laboratorio " + id)
				.param("a", active).param("u", user()).update();
		return id;
	}

	private UUID workOrderRow() {
		UUID patient = patient();
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO work_order (id, patient_id, description, idempotency_key, created_by) VALUES (:id, :p, 'Trabajo sintetico', :k, :u)")
				.param("id", id).param("p", patient).param("k", "k-" + id).param("u", user()).update();
		jdbc.sql("""
				INSERT INTO work_order_item (id, order_id, seq, description, quantity, unit_amount, price_source, custom_reason)
				VALUES (gen_random_uuid(), :o, 1, 'Item sintetico', 1, 900, 'CUSTOM', 'Precio sintetico')""").param("o", id).update();
		return id;
	}

	private UUID labOrderRow(UUID workOrder, UUID laboratory, String cost) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO lab_order (id, work_order_id, laboratory_id, created_by) VALUES (:id, :w, :l, :u)").param("id", id).param("w", workOrder)
				.param("l", laboratory).param("u", user()).update();
		if (cost != null) {
			jdbc.sql("INSERT INTO lab_cost (id, lab_order_id, version, amount, kind, actor) VALUES (gen_random_uuid(), :o, 1, :a::numeric, 'AGREED', :u)")
					.param("o", id).param("a", cost).param("u", user()).update();
		}
		return id;
	}

	private UUID labPaymentRow(UUID laboratory, UUID method, String amount) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				WITH p AS (INSERT INTO lab_payment (id, laboratory_id, amount, paid_at, method_id, idempotency_key, created_by)
				           VALUES (:id, :l, :a::numeric, now(), :m, :k, :u) RETURNING id, amount, method_id, paid_at, created_by)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'OUT', 'LAB_PAYMENT', id, amount, method_id, paid_at, created_by FROM p""")
				.param("id", id).param("l", laboratory).param("a", amount).param("m", method).param("k", "k-" + id).param("u", user()).update();
		return id;
	}

	private void allocationRow(UUID payment, UUID labOrder, UUID laboratory, String amount) {
		jdbc.sql("""
				INSERT INTO lab_payment_allocation (id, lab_payment_id, lab_order_id, laboratory_id, amount, created_by)
				VALUES (gen_random_uuid(), :p, :o, :l, :a::numeric, :u)""").param("p", payment).param("o", labOrder).param("l", laboratory)
				.param("a", amount).param("u", user()).update();
	}

	// ---- V24 ---------------------------------------------------------------------------------------------------------

	@Test
	void expensesVoidsAndAttachmentsAreNeverUpdatedDeletedOrTruncated() {
		UUID category = categoryRow(true);
		UUID method = methodRow();
		UUID expense = expenseRow(category, method, "100", "2026-01-10");
		UUID voided = expenseRow(category, method, "40", "2026-01-11");
		UUID voidId = expenseVoidRow(voided);
		UUID cash = jdbc.sql("SELECT id FROM cash_movement WHERE origin_id = :o").param("o", expense).query(UUID.class).single();
		for (String statement : List.of("UPDATE expense SET amount = 1 WHERE id = '" + expense + "'", "DELETE FROM expense WHERE id = '" + expense + "'",
				"UPDATE expense_void SET reason = 'x' WHERE id = '" + voidId + "'", "DELETE FROM expense_void WHERE id = '" + voidId + "'",
				"UPDATE cash_movement SET amount = 1 WHERE id = '" + cash + "'", "DELETE FROM cash_movement WHERE id = '" + cash + "'",
				"TRUNCATE expense", "TRUNCATE expense_void", "TRUNCATE expense_attachment")) {
			rejected(statement);
		}
		assertThat(count("SELECT count(*) FROM expense WHERE id = '" + expense + "' AND amount = 100")).isEqualTo(1);
		// the category is the only mutable table of V24
		jdbc.sql("UPDATE expense_category SET active = false WHERE id = :id").param("id", category).update();
		rejected("DELETE FROM expense_category WHERE id = '" + category + "'");
	}

	@Test
	void anExpenseOrAVoidWithoutExactlyOneMatchingCashMovementCannotBeCommitted() {
		UUID category = categoryRow(true);
		UUID method = methodRow();
		rejected("INSERT INTO expense (id, expense_date, concept, category_id, amount, method_id, responsible_name, idempotency_key, created_by) VALUES ('"
				+ UUID.randomUUID() + "', '2026-01-10', 'Sin caja', '" + category + "', 10, '" + method + "', 'R', 'k-" + UUID.randomUUID() + "', '" + user() + "')");
		UUID expense = expenseRow(category, method, "100", "2026-01-10");
		rejected("INSERT INTO expense_void (id, expense_id, reason, actor) VALUES ('" + UUID.randomUUID() + "', '" + expense + "', 'Sin caja', '" + user() + "')");
		// wrong amount or direction is refused too
		UUID wrong = UUID.randomUUID();
		assertThatThrownBy(() -> jdbc.sql("""
				WITH e AS (INSERT INTO expense (id, expense_date, concept, category_id, amount, method_id, responsible_name, idempotency_key, created_by)
				           VALUES (:id, '2026-01-10', 'Monto distinto', :c, 10, :m, 'R', :k, :u) RETURNING id, method_id, created_by)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'OUT', 'EXPENSE', id, 11, method_id, now(), created_by FROM e""")
				.param("id", wrong).param("c", category).param("m", method).param("k", "k-" + wrong).param("u", user()).update()).isInstanceOf(DataAccessException.class);
		assertThat(count("SELECT count(*) FROM expense WHERE id = '" + wrong + "'")).isZero();
		// the second movement of an origin is refused by the UNIQUE constraint; a void is recorded once
		rejected("INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by) VALUES ('"
				+ UUID.randomUUID() + "', 'OUT', 'EXPENSE', '" + expense + "', 100, '" + method + "', now(), '" + user() + "')");
		expenseVoidRow(expense);
		assertThatThrownBy(() -> expenseVoidRow(expense)).isInstanceOf(DataAccessException.class);
	}

	@Test
	void theGuardsRefuseAnInactiveCategoryAnInactiveMethodAndAFutureDate() {
		UUID active = categoryRow(true);
		UUID inactive = categoryRow(false);
		UUID method = methodRow();
		assertThatThrownBy(() -> expenseRow(inactive, method, "10", "2026-01-10")).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> expenseRow(active, method, "10", "2999-01-01")).isInstanceOf(DataAccessException.class);
		UUID inactiveMethod = methodRow();
		jdbc.sql("UPDATE payment_method SET active = false WHERE id = :id").param("id", inactiveMethod).update();
		assertThatThrownBy(() -> expenseRow(active, inactiveMethod, "10", "2026-01-10")).isInstanceOf(DataAccessException.class);
		rejected("INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, occurred_at, created_by) VALUES ('" + UUID.randomUUID()
				+ "', 'OUT', 'NOT_AN_ORIGIN', '" + UUID.randomUUID() + "', 1, now(), '" + user() + "')");
		// the origins added by V24 and V25 are admitted by the extended CHECK
		for (String origin : List.of("EXPENSE_VOID", "LAB_PAYMENT_VOID")) {
			assertThat(jdbc.sql("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'cash_movement_origin_type_check' AND conrelid = 'cash_movement'::regclass")
					.query(String.class).single()).contains(origin);
		}
	}

	// ---- V25 ---------------------------------------------------------------------------------------------------------

	@Test
	void labRecordsAreNeverUpdatedDeletedOrTruncatedAndOnlyTheLaboratoryIsMutable() {
		UUID laboratory = laboratoryRow(true);
		UUID method = methodRow();
		UUID labOrder = labOrderRow(workOrderRow(), laboratory, "500");
		UUID payment = labPaymentRow(laboratory, method, "200");
		allocationRow(payment, labOrder, laboratory, "200");
		UUID voidedPayment = labPaymentRow(laboratory, method, "50");
		UUID voidId = UUID.randomUUID();
		jdbc.sql("""
				WITH v AS (INSERT INTO lab_payment_void (id, lab_payment_id, reason, actor) VALUES (:id, :p, 'Motivo', :u) RETURNING id, lab_payment_id, actor)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'IN', 'LAB_PAYMENT_VOID', v.id, p.amount, p.method_id, now(), v.actor FROM v JOIN lab_payment p ON p.id = v.lab_payment_id""")
				.param("id", voidId).param("p", voidedPayment).param("u", user()).update();
		jdbc.sql("INSERT INTO lab_order_date_event (id, lab_order_id, kind, occurred_on, actor) VALUES (gen_random_uuid(), :o, 'REQUESTED', DATE '2026-01-10', :u)")
				.param("o", labOrder).param("u", user()).update();
		jdbc.sql("INSERT INTO lab_cost_reference (id, laboratory_id, service_id, amount, actor) VALUES (gen_random_uuid(), :l, :s, 10, :u)")
				.param("l", laboratory).param("s", service()).param("u", user()).update();
		for (String table : List.of("lab_order", "lab_order_date_event", "lab_cost", "lab_payment", "lab_payment_allocation", "lab_payment_void", "lab_cost_reference")) {
			rejected("UPDATE " + table + " SET id = id");
			rejected("DELETE FROM " + table);
			rejected("TRUNCATE " + table);
		}
		jdbc.sql("UPDATE laboratory SET active = false, contact = 'Nuevo contacto' WHERE id = :id").param("id", laboratory).update();
		rejected("DELETE FROM laboratory WHERE id = '" + laboratory + "'");
	}

	@Test
	void aLabPaymentWithoutItsSingleMatchingCashMovementCannotBeCommitted() {
		UUID laboratory = laboratoryRow(true);
		UUID method = methodRow();
		rejected("INSERT INTO lab_payment (id, laboratory_id, amount, paid_at, method_id, idempotency_key, created_by) VALUES ('" + UUID.randomUUID() + "', '"
				+ laboratory + "', 10, now(), '" + method + "', 'k-" + UUID.randomUUID() + "', '" + user() + "')");
		UUID payment = labPaymentRow(laboratory, method, "100");
		rejected("INSERT INTO lab_payment_void (id, lab_payment_id, reason, actor) VALUES ('" + UUID.randomUUID() + "', '" + payment + "', 'Sin caja', '" + user() + "')");
		rejected("INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by) VALUES ('" + UUID.randomUUID()
				+ "', 'OUT', 'LAB_PAYMENT', '" + payment + "', 100, '" + method + "', now(), '" + user() + "')");
		assertThat(count("SELECT count(*) FROM cash_movement WHERE origin_id = '" + payment + "'")).isEqualTo(1);
	}

	@Test
	void aLabJobIsNeverOverAllocatedAPaymentNeverExceedsItselfAndLaboratoriesAreNeverMixed() {
		UUID laboratory = laboratoryRow(true);
		UUID other = laboratoryRow(true);
		UUID method = methodRow();
		UUID job = labOrderRow(workOrderRow(), laboratory, "500");
		UUID noCost = labOrderRow(workOrderRow(), laboratory, null);
		UUID payment = labPaymentRow(laboratory, method, "400");
		allocationRow(payment, job, laboratory, "300");
		assertThatThrownBy(() -> allocationRow(payment, job, laboratory, "150")).as("payment over-allocated (300 + 150 > 400)").isInstanceOf(DataAccessException.class);
		UUID second = labPaymentRow(laboratory, method, "400");
		assertThatThrownBy(() -> allocationRow(second, job, laboratory, "250")).as("job over-allocated (300 + 250 > 500)").isInstanceOf(DataAccessException.class);
		allocationRow(second, job, laboratory, "200");
		assertThatThrownBy(() -> allocationRow(second, noCost, laboratory, "1")).as("a job without cost owes nothing").isInstanceOf(DataAccessException.class);
		UUID foreign = labPaymentRow(other, method, "100");
		assertThatThrownBy(() -> allocationRow(foreign, job, other, "10")).as("job of another laboratory").isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> allocationRow(foreign, job, laboratory, "10")).as("payment of another laboratory").isInstanceOf(DataAccessException.class);
		assertThat(count("SELECT count(*) FROM lab_order_balance_v WHERE lab_order_id = '" + job + "' AND cost = 500 AND paid = 500 AND outstanding = 0")).isEqualTo(1);
		// a voided payment stops counting and accepts nothing more
		UUID voidId = UUID.randomUUID();
		jdbc.sql("""
				WITH v AS (INSERT INTO lab_payment_void (id, lab_payment_id, reason, actor) VALUES (:id, :p, 'Motivo', :u) RETURNING id, lab_payment_id, actor)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'IN', 'LAB_PAYMENT_VOID', v.id, p.amount, p.method_id, now(), v.actor FROM v JOIN lab_payment p ON p.id = v.lab_payment_id""")
				.param("id", voidId).param("p", second).param("u", user()).update();
		assertThat(count("SELECT count(*) FROM lab_order_balance_v WHERE lab_order_id = '" + job + "' AND paid = 300 AND outstanding = 200")).isEqualTo(1);
		assertThatThrownBy(() -> allocationRow(second, job, laboratory, "1")).isInstanceOf(DataAccessException.class);
	}

	@Test
	void costVersionsAreConsecutiveAdjustmentsNeedAReasonAndTheCostNeverFallsBelowWhatIsPaid() {
		UUID laboratory = laboratoryRow(true);
		UUID method = methodRow();
		UUID job = labOrderRow(workOrderRow(), laboratory, "500");
		UUID payment = labPaymentRow(laboratory, method, "300");
		allocationRow(payment, job, laboratory, "300");
		rejected("INSERT INTO lab_cost (id, lab_order_id, version, amount, kind, actor) VALUES (gen_random_uuid(), '" + job + "', 1, 400, 'AGREED', '" + user() + "')");
		rejected("INSERT INTO lab_cost (id, lab_order_id, version, amount, kind, actor) VALUES (gen_random_uuid(), '" + job + "', 3, 400, 'ADJUSTED', '" + user() + "')");
		rejected("INSERT INTO lab_cost (id, lab_order_id, version, amount, kind, actor) VALUES (gen_random_uuid(), '" + job + "', 2, 400, 'ADJUSTED', '" + user() + "')");
		rejected("INSERT INTO lab_cost (id, lab_order_id, version, amount, kind, reason, actor) VALUES (gen_random_uuid(), '" + job + "', 2, 200, 'ADJUSTED', 'Menos de lo pagado', '" + user() + "')");
		jdbc.sql("INSERT INTO lab_cost (id, lab_order_id, version, amount, kind, reason, actor) VALUES (gen_random_uuid(), :o, 2, 350, 'ADJUSTED', 'Ajuste sintetico', :u)")
				.param("o", job).param("u", user()).update();
		assertThat(count("SELECT count(*) FROM lab_order_balance_v WHERE lab_order_id = '" + job + "' AND cost = 350 AND paid = 300 AND outstanding = 50")).isEqualTo(1);
	}

	@Test
	void aDateChangeKeepsThePreviousValueNeedsAReasonAndMustStartFromTheCurrentOne() {
		UUID job = labOrderRow(workOrderRow(), laboratoryRow(true), null);
		jdbc.sql("INSERT INTO lab_order_date_event (id, lab_order_id, kind, occurred_on, actor) VALUES (gen_random_uuid(), :o, 'RECEIVED', DATE '2026-02-01', :u)")
				.param("o", job).param("u", user()).update();
		rejected("INSERT INTO lab_order_date_event (id, lab_order_id, kind, occurred_on, previous_on, actor) VALUES (gen_random_uuid(), '" + job + "', 'RECEIVED', '2026-02-05', '2026-02-01', '" + user() + "')");
		rejected("INSERT INTO lab_order_date_event (id, lab_order_id, kind, occurred_on, previous_on, reason, actor) VALUES (gen_random_uuid(), '" + job + "', 'RECEIVED', '2026-02-05', '2026-01-01', 'Motivo', '" + user() + "')");
		jdbc.sql("INSERT INTO lab_order_date_event (id, lab_order_id, kind, occurred_on, previous_on, reason, actor) VALUES (gen_random_uuid(), :o, 'RECEIVED', DATE '2026-02-05', DATE '2026-02-01', 'Correccion', :u)")
				.param("o", job).param("u", user()).update();
		assertThat(count("SELECT count(*) FROM lab_order_date_event WHERE lab_order_id = '" + job + "' AND kind = 'RECEIVED'")).isEqualTo(2);
	}
}
