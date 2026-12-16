package com.sonrisa.finance.payments.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * SQL access to the payments (V23). Explicit SQL; the database enforces the invariants (immutability, one cash movement per
 * origin, no over-allocation). Locks: the order rows first (ordered by id), then the payment (advisory), always in that order.
 */
@Repository
public class PaymentRepository {

	public record MethodRow(UUID id, String code, String label, boolean active, boolean requiresReference, Instant createdAt) {
	}

	public record PaymentRow(UUID id, String number, UUID patientId, BigDecimal amount, Instant paidAt, UUID methodId,
			String methodLabel, String reference, String payerType, String payerName, String payerDocument, String payerRelationship,
			String receivedByName, String note, Instant createdAt, boolean reversed, String reversalReason, String reversedByName,
			Instant reversedAt, BigDecimal applied, BigDecimal refunded, BigDecimal unapplied) {
	}

	public record AllocationRow(UUID id, UUID paymentId, UUID orderId, String orderNumber, BigDecimal amount, boolean released) {
	}

	public record OrderLock(UUID id, UUID patientId, String status, String number, BigDecimal agreed, BigDecimal applied) {
	}

	public record OrderSummaryRow(UUID id, String number, String status, String description, BigDecimal agreed, BigDecimal applied,
			BigDecimal outstanding, Instant createdAt) {
	}

	public record BalancesRow(BigDecimal agreed, BigDecimal received, BigDecimal applied, BigDecimal outstanding, BigDecimal credit,
			BigDecimal refunded) {
	}

	public record PatientIdentity(String firstName, String lastName, String documentType, String documentNumber) {
	}

	public record ActiveAllocation(UUID id, UUID paymentId, BigDecimal amount, UUID methodId) {
	}

	public record Mismatch(String kind, UUID patientId, UUID orderId, UUID paymentId, BigDecimal expected, BigDecimal actual) {
	}

	private static final String PAYMENT_SELECT = """
			SELECT p.id, p.number, p.patient_id, p.amount, p.paid_at, p.method_id, m.label AS method_label, p.reference, p.payer_type,
			       p.payer_name, p.payer_document, p.payer_relationship, u.display_name AS received_by_name, p.note, p.created_at,
			       b.reversed, v.reason AS reversal_reason, vu.display_name AS reversed_by_name, v.at AS reversed_at,
			       b.applied, b.refunded, b.unapplied
			FROM payment p
			JOIN payment_method m ON m.id = p.method_id
			JOIN app_user u ON u.id = p.received_by
			JOIN payment_balance_v b ON b.payment_id = p.id
			LEFT JOIN payment_reversal v ON v.payment_id = p.id
			LEFT JOIN app_user vu ON vu.id = v.actor""";

	private final JdbcClient jdbc;

	PaymentRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ---- payment methods -------------------------------------------------------------------------------------------

	public List<MethodRow> methods() {
		return jdbc.sql("SELECT id, code, label, active, requires_reference, created_at FROM payment_method ORDER BY lower(label), id")
				.query(this::mapMethod).list();
	}

	public Optional<MethodRow> method(UUID id) {
		return jdbc.sql("SELECT id, code, label, active, requires_reference, created_at FROM payment_method WHERE id = :id")
				.param("id", id).query(this::mapMethod).optional();
	}

	public boolean methodCodeExists(String code) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM payment_method WHERE code = :c)").param("c", code).query(Boolean.class).single();
	}

	public boolean methodLabelExists(String label, UUID except) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM payment_method WHERE lower(btrim(label)) = lower(btrim(:l)) AND id <> :e)")
				.param("l", label).param("e", except == null ? new UUID(0L, 0L) : except).query(Boolean.class).single();
	}

	public void insertMethod(UUID id, String code, String label, boolean requiresReference, UUID actor) {
		jdbc.sql("INSERT INTO payment_method (id, code, label, requires_reference, created_by) VALUES (:id, :code, :label, :req, :by)")
				.param("id", id).param("code", code).param("label", label).param("req", requiresReference).param("by", actor).update();
	}

	public void updateMethod(UUID id, String label, boolean requiresReference, boolean active) {
		jdbc.sql("UPDATE payment_method SET label = :label, requires_reference = :req, active = :active, updated_at = now() WHERE id = :id")
				.param("id", id).param("label", label).param("req", requiresReference).param("active", active).update();
	}

	// ---- locks and balances ----------------------------------------------------------------------------------------

	/** Locks one order row ({@code SELECT ... FOR UPDATE}); callers lock several orders in ascending id order. */
	public Optional<OrderLock> lockOrder(UUID orderId) {
		return jdbc.sql("""
				SELECT o.id, o.patient_id, o.status, o.number FROM work_order o WHERE o.id = :id FOR UPDATE""")
				.param("id", orderId)
				.query((rs, n) -> new OrderLock(rs.getObject("id", UUID.class), rs.getObject("patient_id", UUID.class),
						rs.getString("status"), rs.getString("number"), null, null))
				.optional()
				.map(lock -> {
					BigDecimal[] amounts = orderAmounts(orderId);
					return new OrderLock(lock.id(), lock.patientId(), lock.status(), lock.number(), amounts[0], amounts[1]);
				});
	}

	private BigDecimal[] orderAmounts(UUID orderId) {
		return jdbc.sql("SELECT agreed_amount, applied_amount FROM work_order_balance_v WHERE order_id = :id").param("id", orderId)
				.query((rs, n) -> new BigDecimal[] { rs.getBigDecimal("agreed_amount"), rs.getBigDecimal("applied_amount") }).single();
	}

	/** Serializes every operation on one payment (same advisory lock as the database guards; re-entrant). */
	public void lockPayment(UUID paymentId) {
		jdbc.sql("SELECT payment_lock(:id)").param("id", paymentId).query((rs, n) -> 1).list();
	}

	public BigDecimal appliedToOrder(UUID orderId) {
		return jdbc.sql("SELECT coalesce(sum(amount), 0) FROM payment_allocation_active_v WHERE order_id = :id").param("id", orderId)
				.query(BigDecimal.class).single();
	}

	// ---- reads -----------------------------------------------------------------------------------------------------

	public Optional<UUID> findIdByKey(UUID patientId, String key) {
		return jdbc.sql("SELECT id FROM payment WHERE patient_id = :p AND idempotency_key = :k").param("p", patientId).param("k", key)
				.query((rs, n) -> rs.getObject("id", UUID.class)).optional();
	}

	/** The allocations written together with the payment (same transaction); later "apply credit" allocations are excluded. */
	public java.util.Map<UUID, BigDecimal> creationAllocations(UUID paymentId) {
		java.util.Map<UUID, BigDecimal> result = new java.util.HashMap<>();
		jdbc.sql("""
				SELECT a.order_id, a.amount FROM payment_allocation a JOIN payment p ON p.id = a.payment_id
				WHERE a.payment_id = :id AND a.created_at = p.created_at""").param("id", paymentId)
				.query((rs, n) -> {
					result.put(rs.getObject("order_id", UUID.class), rs.getBigDecimal("amount"));
					return 1;
				}).list();
		return result;
	}

	/** A payment of the same patient, amount and method inside the window that is not reversed (RF-104). */
	public Optional<UUID> findPossibleDuplicate(UUID patientId, BigDecimal amount, UUID methodId, int windowMinutes) {
		return jdbc.sql("""
				SELECT p.id FROM payment p
				WHERE p.patient_id = :patient AND p.amount = :amount AND p.method_id = :method
				  AND p.created_at > now() - make_interval(mins => :window)
				  AND NOT EXISTS (SELECT 1 FROM payment_reversal v WHERE v.payment_id = p.id)
				ORDER BY p.created_at DESC LIMIT 1""")
				.param("patient", patientId).param("amount", amount).param("method", methodId).param("window", windowMinutes)
				.query((rs, n) -> rs.getObject("id", UUID.class)).optional();
	}

	public Optional<PaymentRow> payment(UUID id) {
		return jdbc.sql(PAYMENT_SELECT + " WHERE p.id = :id").param("id", id).query(this::mapPayment).optional();
	}

	public List<PaymentRow> paymentsOfPatient(UUID patientId, int limit) {
		return jdbc.sql(PAYMENT_SELECT + " WHERE p.patient_id = :patient ORDER BY p.paid_at DESC, p.id DESC LIMIT :limit")
				.param("patient", patientId).param("limit", limit).query(this::mapPayment).list();
	}

	public List<AllocationRow> allocations(Collection<UUID> paymentIds) {
		if (paymentIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("""
				SELECT a.id, a.payment_id, a.order_id, o.number, a.amount,
				       (r.id IS NOT NULL) AS released
				FROM payment_allocation a
				JOIN work_order o ON o.id = a.order_id
				LEFT JOIN payment_allocation_release r ON r.allocation_id = a.id
				WHERE a.payment_id IN (:ids) ORDER BY a.created_at, a.id""").param("ids", paymentIds)
				.query((rs, n) -> new AllocationRow(rs.getObject("id", UUID.class), rs.getObject("payment_id", UUID.class),
						rs.getObject("order_id", UUID.class), rs.getString("number"), rs.getBigDecimal("amount"), rs.getBoolean("released")))
				.list();
	}

	/** The allocation if it belongs to the payment; its release state is in {@link AllocationRow#released()}. */
	public Optional<AllocationRow> allocation(UUID paymentId, UUID allocationId) {
		return allocations(List.of(paymentId)).stream().filter(a -> a.id().equals(allocationId)).findFirst();
	}

	public List<ActiveAllocation> activeAllocationsOfOrder(UUID orderId) {
		return jdbc.sql("""
				SELECT a.id, a.payment_id, a.amount, p.method_id
				FROM payment_allocation_active_v a JOIN payment p ON p.id = a.payment_id
				WHERE a.order_id = :id ORDER BY a.payment_id, a.id""").param("id", orderId)
				.query((rs, n) -> new ActiveAllocation(rs.getObject("id", UUID.class), rs.getObject("payment_id", UUID.class),
						rs.getBigDecimal("amount"), rs.getObject("method_id", UUID.class)))
				.list();
	}

	public Optional<PatientIdentity> patientIdentity(UUID patientId) {
		return jdbc.sql("SELECT first_name, last_name, document_type, document_number FROM patient WHERE id = :id").param("id", patientId)
				.query((rs, n) -> new PatientIdentity(rs.getString("first_name"), rs.getString("last_name"), rs.getString("document_type"),
						rs.getString("document_number")))
				.optional();
	}

	public BalancesRow balances(UUID patientId) {
		return jdbc.sql("SELECT agreed, received, applied, outstanding, credit, refunded FROM patient_balance_v WHERE patient_id = :p")
				.param("p", patientId)
				.query((rs, n) -> new BalancesRow(rs.getBigDecimal("agreed"), rs.getBigDecimal("received"), rs.getBigDecimal("applied"),
						rs.getBigDecimal("outstanding"), rs.getBigDecimal("credit"), rs.getBigDecimal("refunded")))
				.optional().orElse(new BalancesRow(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
						BigDecimal.ZERO));
	}

	public List<OrderSummaryRow> orderSummaries(UUID patientId, int limit) {
		return jdbc.sql("""
				SELECT order_id, number, status, description, agreed_amount, applied_amount, outstanding_amount, created_at
				FROM work_order_balance_v WHERE patient_id = :p ORDER BY created_at DESC, order_id DESC LIMIT :limit""")
				.param("p", patientId).param("limit", limit)
				.query((rs, n) -> new OrderSummaryRow(rs.getObject("order_id", UUID.class), rs.getString("number"), rs.getString("status"),
						rs.getString("description"), rs.getBigDecimal("agreed_amount"), rs.getBigDecimal("applied_amount"),
						rs.getBigDecimal("outstanding_amount"), instant(rs, "created_at")))
				.list();
	}

	// ---- writes ----------------------------------------------------------------------------------------------------

	/** Inserts the payment; empty when the idempotency key already exists (a concurrent duplicate request). */
	public boolean insertPayment(UUID id, UUID patientId, BigDecimal amount, Instant paidAt, UUID methodId, String reference,
			String payerType, String payerName, String payerDocument, String payerRelationship, UUID receivedBy, String note,
			String idempotencyKey) {
		return jdbc.sql("""
				INSERT INTO payment (id, patient_id, amount, paid_at, method_id, reference, payer_type, payer_name, payer_document,
				                     payer_relationship, received_by, note, idempotency_key)
				VALUES (:id, :patient, :amount, :paidAt, :method, :ref, :ptype, :pname, :pdoc, :prel, :by, :note, :key)
				ON CONFLICT (patient_id, idempotency_key) DO NOTHING
				RETURNING id""")
				.param("id", id).param("patient", patientId).param("amount", amount).param("paidAt", odt(paidAt)).param("method", methodId)
				.param("ref", reference, Types.VARCHAR).param("ptype", payerType).param("pname", payerName, Types.VARCHAR)
				.param("pdoc", payerDocument, Types.VARCHAR).param("prel", payerRelationship, Types.VARCHAR).param("by", receivedBy)
				.param("note", note, Types.VARCHAR).param("key", idempotencyKey)
				.query((rs, n) -> rs.getObject("id", UUID.class)).optional().isPresent();
	}

	public void insertAllocation(UUID id, UUID paymentId, UUID orderId, UUID patientId, BigDecimal amount, UUID actor) {
		jdbc.sql("""
				INSERT INTO payment_allocation (id, payment_id, order_id, patient_id, amount, created_by)
				VALUES (:id, :payment, :order, :patient, :amount, :by)""")
				.param("id", id).param("payment", paymentId).param("order", orderId).param("patient", patientId).param("amount", amount)
				.param("by", actor).update();
	}

	public void insertRelease(UUID id, UUID allocationId, String reason, UUID actor) {
		jdbc.sql("INSERT INTO payment_allocation_release (id, allocation_id, reason, actor) VALUES (:id, :allocation, :reason, :actor)")
				.param("id", id).param("allocation", allocationId).param("reason", reason).param("actor", actor).update();
	}

	public void insertReversal(UUID id, UUID paymentId, String reason, UUID actor) {
		jdbc.sql("INSERT INTO payment_reversal (id, payment_id, reason, actor) VALUES (:id, :payment, :reason, :actor)")
				.param("id", id).param("payment", paymentId).param("reason", reason).param("actor", actor).update();
	}

	public void insertRefund(UUID id, UUID paymentId, UUID patientId, BigDecimal amount, UUID methodId, String reference, String reason,
			Instant refundedAt, UUID actor) {
		jdbc.sql("""
				INSERT INTO refund (id, payment_id, patient_id, amount, method_id, reference, reason, refunded_at, actor)
				VALUES (:id, :payment, :patient, :amount, :method, :ref, :reason, :at, :actor)""")
				.param("id", id).param("payment", paymentId).param("patient", patientId).param("amount", amount).param("method", methodId)
				.param("ref", reference, Types.VARCHAR).param("reason", reason).param("at", odt(refundedAt)).param("actor", actor)
				.update();
	}

	/** The single cash movement of an origin (UNIQUE (origin_type, origin_id)). */
	public void insertCashMovement(String direction, String originType, UUID originId, BigDecimal amount, UUID methodId,
			Instant occurredAt, UUID actor) {
		jdbc.sql("""
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				VALUES (:id, :direction, :type, :origin, :amount, :method, :at, :by)""")
				.param("id", UUID.randomUUID()).param("direction", direction).param("type", originType).param("origin", originId)
				.param("amount", amount).param("method", methodId).param("at", odt(occurredAt)).param("by", actor).update();
	}

	// ---- verification (RF-130) -------------------------------------------------------------------------------------

	/** Differences between the cash ledger and the balances derived from the payment movements, and impossible states. */
	public List<Mismatch> verify(UUID patientId) {
		UUID none = new UUID(0L, 0L);
		boolean all = patientId == null;
		UUID scope = all ? none : patientId;
		List<Mismatch> result = new java.util.ArrayList<>(jdbc.sql("""
				WITH movement AS (
				    SELECT c.direction, c.amount, pay.patient_id
				    FROM cash_movement c JOIN payment pay ON c.origin_type = 'PAYMENT' AND c.origin_id = pay.id
				    UNION ALL
				    SELECT c.direction, c.amount, pay.patient_id
				    FROM cash_movement c JOIN payment_reversal r ON c.origin_type = 'PAYMENT_REVERSAL' AND c.origin_id = r.id
				    JOIN payment pay ON pay.id = r.payment_id
				    UNION ALL
				    SELECT c.direction, c.amount, rf.patient_id
				    FROM cash_movement c JOIN refund rf ON c.origin_type = 'REFUND' AND c.origin_id = rf.id
				), ledger AS (
				    SELECT patient_id, sum(CASE direction WHEN 'IN' THEN amount ELSE -amount END) AS net FROM movement GROUP BY patient_id
				)
				SELECT b.patient_id, b.received - b.refunded AS expected, coalesce(l.net, 0) AS actual
				FROM patient_balance_v b LEFT JOIN ledger l ON l.patient_id = b.patient_id
				WHERE (:all OR b.patient_id = :scope) AND b.received - b.refunded <> coalesce(l.net, 0)""")
				.param("all", all).param("scope", scope)
				.query((rs, n) -> new Mismatch("CASH_LEDGER_MISMATCH", rs.getObject("patient_id", UUID.class), null, null,
						rs.getBigDecimal("expected"), rs.getBigDecimal("actual")))
				.list());
		result.addAll(jdbc.sql("""
				SELECT patient_id, order_id, agreed_amount, applied_amount FROM work_order_balance_v
				WHERE applied_amount > agreed_amount AND (:all OR patient_id = :scope)""")
				.param("all", all).param("scope", scope)
				.query((rs, n) -> new Mismatch("ORDER_OVER_APPLIED", rs.getObject("patient_id", UUID.class),
						rs.getObject("order_id", UUID.class), null, rs.getBigDecimal("agreed_amount"), rs.getBigDecimal("applied_amount")))
				.list());
		result.addAll(jdbc.sql("""
				SELECT patient_id, payment_id, amount, applied + refunded AS used FROM payment_balance_v
				WHERE NOT reversed AND applied + refunded > amount AND (:all OR patient_id = :scope)""")
				.param("all", all).param("scope", scope)
				.query((rs, n) -> new Mismatch("PAYMENT_OVER_ALLOCATED", rs.getObject("patient_id", UUID.class), null,
						rs.getObject("payment_id", UUID.class), rs.getBigDecimal("amount"), rs.getBigDecimal("used")))
				.list());
		result.addAll(jdbc.sql("""
				SELECT pay.patient_id, pay.id AS payment_id FROM payment pay
				WHERE (:all OR pay.patient_id = :scope)
				  AND (SELECT count(*) FROM cash_movement c WHERE c.origin_type = 'PAYMENT' AND c.origin_id = pay.id) <> 1
				UNION ALL
				SELECT pay.patient_id, pay.id FROM payment_reversal r JOIN payment pay ON pay.id = r.payment_id
				WHERE (:all OR pay.patient_id = :scope)
				  AND (SELECT count(*) FROM cash_movement c WHERE c.origin_type = 'PAYMENT_REVERSAL' AND c.origin_id = r.id) <> 1
				UNION ALL
				SELECT rf.patient_id, rf.payment_id FROM refund rf
				WHERE (:all OR rf.patient_id = :scope)
				  AND (SELECT count(*) FROM cash_movement c WHERE c.origin_type = 'REFUND' AND c.origin_id = rf.id) <> 1""")
				.param("all", all).param("scope", scope)
				.query((rs, n) -> new Mismatch("CASH_MOVEMENT_COUNT", rs.getObject("patient_id", UUID.class), null,
						rs.getObject("payment_id", UUID.class), BigDecimal.ONE, null))
				.list());
		return result;
	}

	// ---- mapping ---------------------------------------------------------------------------------------------------

	private static OffsetDateTime odt(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private MethodRow mapMethod(ResultSet rs, int n) throws SQLException {
		return new MethodRow(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("label"), rs.getBoolean("active"),
				rs.getBoolean("requires_reference"), instant(rs, "created_at"));
	}

	private PaymentRow mapPayment(ResultSet rs, int n) throws SQLException {
		return new PaymentRow(rs.getObject("id", UUID.class), rs.getString("number"), rs.getObject("patient_id", UUID.class),
				rs.getBigDecimal("amount"), instant(rs, "paid_at"), rs.getObject("method_id", UUID.class), rs.getString("method_label"),
				rs.getString("reference"), rs.getString("payer_type"), rs.getString("payer_name"), rs.getString("payer_document"),
				rs.getString("payer_relationship"), rs.getString("received_by_name"), rs.getString("note"), instant(rs, "created_at"),
				rs.getBoolean("reversed"), rs.getString("reversal_reason"), rs.getString("reversed_by_name"), instant(rs, "reversed_at"),
				rs.getBigDecimal("applied"), rs.getBigDecimal("refunded"), rs.getBigDecimal("unapplied"));
	}
}
