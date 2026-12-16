package com.sonrisa.finance.reports.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Read-only SQL of the finance reports (F5). It only SELECTs from the cash ledger, the balance views and the expenses; it never
 * writes (the application role could not write the ledger anyway: append-only). Every filter is optional through {@code CAST(:x AS ...)}.
 */
@Repository
public class ReportRepository {

	/** Cash ledger totals by origin type over a window; the direction is implied by the origin. */
	public record LedgerTotals(Map<String, BigDecimal> byOrigin) {
		public BigDecimal of(String origin) {
			return byOrigin.getOrDefault(origin, BigDecimal.ZERO);
		}
	}

	public record AccruedRow(BigDecimal agreed, BigDecimal adjustments, long orders) {
	}

	public record CashDayRow(LocalDate day, String method, BigDecimal in, BigDecimal out) {
	}

	public record ReceivableRow(UUID orderId, String number, String status, UUID patientId, String patientName, BigDecimal agreed,
			BigDecimal applied, BigDecimal outstanding, Instant createdAt) {
	}

	public record CreditRow(UUID patientId, String patientName, BigDecimal credit) {
	}

	public record CategoryRow(UUID id, String label, BigDecimal total, long count, long voided) {
	}

	public record LaboratoryRow(UUID id, String name, BigDecimal cost, BigDecimal paid, BigDecimal outstanding, BigDecimal unapplied,
			BigDecimal paymentsInPeriod) {
	}

	public record OrderRow(UUID orderId, String number, UUID patientId, String patientName, String status, BigDecimal agreed,
			BigDecimal applied, BigDecimal outstanding, Instant createdAt) {
	}

	private final JdbcClient jdbc;

	ReportRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static OffsetDateTime utc(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	// ---- summary ---------------------------------------------------------------------------------------------------

	/** Whole ledger of the window (global scope). */
	public LedgerTotals ledger(Instant from, Instant to) {
		Map<String, BigDecimal> totals = new HashMap<>();
		jdbc.sql("""
				SELECT origin_type, sum(amount) AS total FROM cash_movement
				WHERE occurred_at >= :from AND occurred_at < :to GROUP BY origin_type""")
				.param("from", utc(from)).param("to", utc(to))
				.query((rs, n) -> totals.put(rs.getString("origin_type"), rs.getBigDecimal("total"))).list();
		return new LedgerTotals(totals);
	}

	/** Ledger rows that belong to the payments, reversals and refunds of one patient. */
	public LedgerTotals ledgerOfPatient(UUID patient, Instant from, Instant to) {
		Map<String, BigDecimal> totals = new HashMap<>();
		jdbc.sql("""
				SELECT c.origin_type, sum(c.amount) AS total FROM cash_movement c
				WHERE c.occurred_at >= :from AND c.occurred_at < :to AND (
				      (c.origin_type = 'PAYMENT' AND EXISTS (SELECT 1 FROM payment p WHERE p.id = c.origin_id AND p.patient_id = :patient))
				   OR (c.origin_type = 'PAYMENT_REVERSAL' AND EXISTS (SELECT 1 FROM payment_reversal r JOIN payment p ON p.id = r.payment_id
				                                                       WHERE r.id = c.origin_id AND p.patient_id = :patient))
				   OR (c.origin_type = 'REFUND' AND EXISTS (SELECT 1 FROM refund f WHERE f.id = c.origin_id AND f.patient_id = :patient)))
				GROUP BY c.origin_type""")
				.param("from", utc(from)).param("to", utc(to)).param("patient", patient)
				.query((rs, n) -> totals.put(rs.getString("origin_type"), rs.getBigDecimal("total"))).list();
		return new LedgerTotals(totals);
	}

	/** Money of the payments received (and reversed) in the window, limited to the allocations to one order that were not released. */
	public LedgerTotals ledgerOfOrder(UUID order, Instant from, Instant to) {
		Map<String, BigDecimal> totals = new HashMap<>();
		jdbc.sql("""
				SELECT 'PAYMENT' AS origin_type, coalesce(sum(a.amount), 0) AS total
				FROM cash_movement c JOIN payment_allocation a ON a.payment_id = c.origin_id AND a.order_id = :order
				WHERE c.origin_type = 'PAYMENT' AND c.occurred_at >= :from AND c.occurred_at < :to
				  AND NOT EXISTS (SELECT 1 FROM payment_allocation_release l WHERE l.allocation_id = a.id)
				UNION ALL
				SELECT 'PAYMENT_REVERSAL', coalesce(sum(a.amount), 0)
				FROM cash_movement c JOIN payment_reversal r ON r.id = c.origin_id
				     JOIN payment_allocation a ON a.payment_id = r.payment_id AND a.order_id = :order
				WHERE c.origin_type = 'PAYMENT_REVERSAL' AND c.occurred_at >= :from AND c.occurred_at < :to
				  AND NOT EXISTS (SELECT 1 FROM payment_allocation_release l WHERE l.allocation_id = a.id)""")
				.param("from", utc(from)).param("to", utc(to)).param("order", order)
				.query((rs, n) -> totals.put(rs.getString("origin_type"), rs.getBigDecimal("total"))).list();
		return new LedgerTotals(totals);
	}

	public AccruedRow accrued(Instant from, Instant to, UUID patient, UUID order) {
		return jdbc.sql("""
				SELECT coalesce(sum(v.agreed_amount), 0) AS agreed, coalesce(sum(v.adjustments_amount), 0) AS adjustments, count(*) AS orders
				FROM work_order o JOIN work_order_value_v v ON v.order_id = o.id
				WHERE o.status <> 'CANCELADA' AND o.created_at >= :from AND o.created_at < :to
				  AND (CAST(:patient AS uuid) IS NULL OR o.patient_id = CAST(:patient AS uuid))
				  AND (CAST(:order AS uuid) IS NULL OR o.id = CAST(:order AS uuid))""")
				.param("from", utc(from)).param("to", utc(to)).param("patient", patient, Types.OTHER).param("order", order, Types.OTHER)
				.query((rs, n) -> new AccruedRow(rs.getBigDecimal("agreed"), rs.getBigDecimal("adjustments"), rs.getLong("orders"))).single();
	}

	public BigDecimal receivable(UUID patient, UUID order) {
		return jdbc.sql("""
				SELECT coalesce(sum(outstanding_amount), 0) FROM work_order_balance_v
				WHERE status <> 'CANCELADA'
				  AND (CAST(:patient AS uuid) IS NULL OR patient_id = CAST(:patient AS uuid))
				  AND (CAST(:order AS uuid) IS NULL OR order_id = CAST(:order AS uuid))""")
				.param("patient", patient, Types.OTHER).param("order", order, Types.OTHER).query(BigDecimal.class).single();
	}

	public BigDecimal credit(UUID patient) {
		return jdbc.sql("""
				SELECT coalesce(sum(unapplied), 0) FROM payment_balance_v
				WHERE CAST(:patient AS uuid) IS NULL OR patient_id = CAST(:patient AS uuid)""")
				.param("patient", patient, Types.OTHER).query(BigDecimal.class).single();
	}

	public BigDecimal labPayable() {
		return jdbc.sql("SELECT coalesce(sum(outstanding), 0) FROM laboratory_balance_v").query(BigDecimal.class).single();
	}

	public long missingLabCosts() {
		return jdbc.sql("SELECT count(*) FROM lab_order o WHERE NOT EXISTS (SELECT 1 FROM lab_cost c WHERE c.lab_order_id = o.id)")
				.query(Long.class).single();
	}

	// ---- cash movements --------------------------------------------------------------------------------------------

	public List<CashDayRow> cashDays(Instant from, Instant to, String zone, UUID method, String direction,
			boolean expensesVisible, boolean labVisible, int limit) {
		return jdbc.sql("""
				SELECT (c.occurred_at AT TIME ZONE CAST(:zone AS text))::date AS day, coalesce(m.label, 'Sin medio') AS method,
				       coalesce(sum(c.amount) FILTER (WHERE c.direction = 'IN'), 0) AS in_amount,
				       coalesce(sum(c.amount) FILTER (WHERE c.direction = 'OUT'), 0) AS out_amount
				FROM cash_movement c LEFT JOIN payment_method m ON m.id = c.method_id
				WHERE c.occurred_at >= :from AND c.occurred_at < :to
				  AND (CAST(:method AS uuid) IS NULL OR c.method_id = CAST(:method AS uuid))
				  AND (CAST(:direction AS varchar) IS NULL OR c.direction = CAST(:direction AS varchar))
				  AND (CAST(:expenses AS boolean) OR c.origin_type NOT IN ('EXPENSE', 'EXPENSE_VOID'))
				  AND (CAST(:labs AS boolean) OR c.origin_type NOT IN ('LAB_PAYMENT', 'LAB_PAYMENT_VOID'))
				GROUP BY 1, 2 ORDER BY 1, 2 LIMIT :limit""")
				.param("from", utc(from)).param("to", utc(to)).param("zone", zone).param("method", method, Types.OTHER)
				.param("direction", direction, Types.VARCHAR).param("expenses", expensesVisible).param("labs", labVisible)
				.param("limit", limit)
				.query((rs, n) -> new CashDayRow(rs.getObject("day", LocalDate.class), rs.getString("method"), rs.getBigDecimal("in_amount"),
						rs.getBigDecimal("out_amount")))
				.list();
	}

	// ---- receivables -----------------------------------------------------------------------------------------------

	public List<ReceivableRow> receivables(Instant createdBefore, int limit) {
		return jdbc.sql("""
				SELECT b.order_id, b.number, b.status, b.patient_id, p.first_name || ' ' || p.last_name AS patient_name,
				       b.agreed_amount, b.applied_amount, b.outstanding_amount, b.created_at
				FROM work_order_balance_v b JOIN patient p ON p.id = b.patient_id
				WHERE b.status <> 'CANCELADA' AND b.outstanding_amount > 0 AND b.created_at < :before
				ORDER BY b.created_at, b.number LIMIT :limit""")
				.param("before", utc(createdBefore)).param("limit", limit)
				.query((rs, n) -> new ReceivableRow(rs.getObject("order_id", UUID.class), rs.getString("number"), rs.getString("status"),
						rs.getObject("patient_id", UUID.class), rs.getString("patient_name"), rs.getBigDecimal("agreed_amount"),
						rs.getBigDecimal("applied_amount"), rs.getBigDecimal("outstanding_amount"), instant(rs, "created_at")))
				.list();
	}

	public List<CreditRow> credits(int limit) {
		return jdbc.sql("""
				SELECT b.patient_id, p.first_name || ' ' || p.last_name AS patient_name, sum(b.unapplied) AS credit
				FROM payment_balance_v b JOIN patient p ON p.id = b.patient_id
				GROUP BY b.patient_id, p.first_name, p.last_name HAVING sum(b.unapplied) > 0
				ORDER BY p.last_name, p.first_name, b.patient_id LIMIT :limit""")
				.param("limit", limit)
				.query((rs, n) -> new CreditRow(rs.getObject("patient_id", UUID.class), rs.getString("patient_name"), rs.getBigDecimal("credit")))
				.list();
	}

	// ---- expenses, laboratories, orders ----------------------------------------------------------------------------

	public List<CategoryRow> expensesByCategory(LocalDate from, LocalDate to) {
		return jdbc.sql("""
				SELECT c.id, c.label,
				       coalesce(sum(e.amount) FILTER (WHERE NOT s.voided), 0) AS total,
				       count(*) FILTER (WHERE NOT s.voided) AS cnt, count(*) FILTER (WHERE s.voided) AS voided_cnt
				FROM expense e JOIN expense_category c ON c.id = e.category_id JOIN expense_status_v s ON s.expense_id = e.id
				WHERE e.expense_date BETWEEN :from AND :to
				GROUP BY c.id, c.label ORDER BY total DESC, c.label, c.id""")
				.param("from", from, Types.DATE).param("to", to, Types.DATE)
				.query((rs, n) -> new CategoryRow(rs.getObject("id", UUID.class), rs.getString("label"), rs.getBigDecimal("total"),
						rs.getLong("cnt"), rs.getLong("voided_cnt")))
				.list();
	}

	public List<LaboratoryRow> laboratories(Instant from, Instant to, UUID laboratory) {
		return jdbc.sql("""
				SELECT l.id, l.name, b.cost_registered, b.paid, b.outstanding, b.unapplied_payments,
				       coalesce(pp.total, 0) AS payments_period
				FROM laboratory l JOIN laboratory_balance_v b ON b.laboratory_id = l.id
				LEFT JOIN (
				    SELECT m.laboratory_id, sum(CASE m.direction WHEN 'OUT' THEN m.amount ELSE -m.amount END) AS total FROM (
				        SELECT lp.laboratory_id, c.direction, c.amount FROM cash_movement c
				        JOIN lab_payment lp ON c.origin_type = 'LAB_PAYMENT' AND lp.id = c.origin_id
				        WHERE c.occurred_at >= :from AND c.occurred_at < :to
				        UNION ALL
				        SELECT lp.laboratory_id, c.direction, c.amount FROM cash_movement c
				        JOIN lab_payment_void v ON c.origin_type = 'LAB_PAYMENT_VOID' AND v.id = c.origin_id
				        JOIN lab_payment lp ON lp.id = v.lab_payment_id
				        WHERE c.occurred_at >= :from AND c.occurred_at < :to) m
				    GROUP BY m.laboratory_id) pp ON pp.laboratory_id = l.id
				WHERE CAST(:laboratory AS uuid) IS NULL OR l.id = CAST(:laboratory AS uuid)
				ORDER BY lower(l.name), l.id""")
				.param("from", utc(from)).param("to", utc(to)).param("laboratory", laboratory, Types.OTHER)
				.query((rs, n) -> new LaboratoryRow(rs.getObject("id", UUID.class), rs.getString("name"), rs.getBigDecimal("cost_registered"),
						rs.getBigDecimal("paid"), rs.getBigDecimal("outstanding"), rs.getBigDecimal("unapplied_payments"),
						rs.getBigDecimal("payments_period")))
				.list();
	}

	public List<OrderRow> orders(Instant from, Instant to, String status, UUID patient, int limit) {
		return jdbc.sql("""
				SELECT b.order_id, b.number, b.patient_id, p.first_name || ' ' || p.last_name AS patient_name, b.status,
				       b.agreed_amount, b.applied_amount, b.outstanding_amount, b.created_at
				FROM work_order_balance_v b JOIN patient p ON p.id = b.patient_id
				WHERE b.created_at >= :from AND b.created_at < :to
				  AND (CAST(:status AS varchar) IS NULL OR b.status = CAST(:status AS varchar))
				  AND (CAST(:patient AS uuid) IS NULL OR b.patient_id = CAST(:patient AS uuid))
				ORDER BY b.created_at, b.number LIMIT :limit""")
				.param("from", utc(from)).param("to", utc(to)).param("status", status, Types.VARCHAR).param("patient", patient, Types.OTHER)
				.param("limit", limit)
				.query((rs, n) -> new OrderRow(rs.getObject("order_id", UUID.class), rs.getString("number"), rs.getObject("patient_id", UUID.class),
						rs.getString("patient_name"), rs.getString("status"), rs.getBigDecimal("agreed_amount"), rs.getBigDecimal("applied_amount"),
						rs.getBigDecimal("outstanding_amount"), instant(rs, "created_at")))
				.list();
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}
}
