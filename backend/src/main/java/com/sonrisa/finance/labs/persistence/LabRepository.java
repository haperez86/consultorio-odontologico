package com.sonrisa.finance.labs.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * SQL access to the laboratories (V25). Explicit SQL; the database enforces immutability, one cash movement per origin and the guards.
 * Locks: the lab job rows first (ordered by id), then the payment (advisory), always in that order.
 */
@Repository
public class LabRepository {

	public record LaboratoryRow(UUID id, String name, String contact, boolean active, Instant createdAt) {
	}

	public record CostReferenceRow(UUID id, UUID laboratoryId, UUID serviceId, String serviceName, BigDecimal amount, String reason,
			String actorName, Instant at) {
	}

	public record WorkOrderRef(UUID id, String number) {
	}

	public record LabOrderRow(UUID id, UUID workOrderId, String workOrderNumber, UUID workOrderItemId, UUID laboratoryId,
			String laboratoryName, String note, LocalDate requestedOn, LocalDate receivedOn, LocalDate deliveredOn, BigDecimal cost,
			BigDecimal paid, String createdByName, Instant createdAt) {
	}

	public record CostRow(UUID labOrderId, int version, BigDecimal amount, String kind, String reason, String actorName, Instant at) {
	}

	public record DateEventRow(UUID labOrderId, String kind, LocalDate occurredOn, LocalDate previousOn, String reason, String actorName,
			Instant at) {
	}

	public record PaymentRow(UUID id, String number, UUID laboratoryId, BigDecimal amount, Instant paidAt, UUID methodId, String methodLabel,
			String reference, String note, boolean voided, String voidReason, String voidedByName, Instant voidedAt, BigDecimal applied,
			BigDecimal unapplied, String createdByName, Instant createdAt) {
	}

	public record AllocationRow(UUID paymentId, UUID labOrderId, BigDecimal amount) {
	}

	public record BalanceRow(BigDecimal cost, BigDecimal paid, BigDecimal outstanding, BigDecimal unapplied) {
	}

	private static final String ORDER_SELECT = """
			SELECT o.id, o.work_order_id, w.number AS work_order_number, o.work_order_item_id, o.laboratory_id, l.name AS laboratory_name,
			       o.note, o.created_at, u.display_name AS created_by_name,
			       (SELECT e.occurred_on FROM lab_order_date_event e WHERE e.lab_order_id = o.id AND e.kind = 'REQUESTED' ORDER BY e.at DESC, e.id DESC LIMIT 1) AS requested_on,
			       (SELECT e.occurred_on FROM lab_order_date_event e WHERE e.lab_order_id = o.id AND e.kind = 'RECEIVED' ORDER BY e.at DESC, e.id DESC LIMIT 1) AS received_on,
			       (SELECT e.occurred_on FROM lab_order_date_event e WHERE e.lab_order_id = o.id AND e.kind = 'DELIVERED' ORDER BY e.at DESC, e.id DESC LIMIT 1) AS delivered_on,
			       c.amount AS cost, coalesce(b.paid, 0) AS paid
			FROM lab_order o
			JOIN work_order w ON w.id = o.work_order_id
			JOIN laboratory l ON l.id = o.laboratory_id
			JOIN app_user u ON u.id = o.created_by
			LEFT JOIN lab_cost_current_v c ON c.lab_order_id = o.id
			LEFT JOIN lab_order_balance_v b ON b.lab_order_id = o.id""";

	private static final String PAYMENT_SELECT = """
			SELECT p.id, p.number, p.laboratory_id, p.amount, p.paid_at, p.method_id, m.label AS method_label, p.reference, p.note,
			       b.voided, v.reason AS void_reason, vu.display_name AS voided_by_name, v.at AS voided_at, b.applied, b.unapplied,
			       u.display_name AS created_by_name, p.created_at
			FROM lab_payment p
			JOIN payment_method m ON m.id = p.method_id
			JOIN app_user u ON u.id = p.created_by
			JOIN lab_payment_balance_v b ON b.lab_payment_id = p.id
			LEFT JOIN lab_payment_void v ON v.lab_payment_id = p.id
			LEFT JOIN app_user vu ON vu.id = v.actor""";

	private final JdbcClient jdbc;

	LabRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ---- laboratories ----------------------------------------------------------------------------------------------

	public List<LaboratoryRow> laboratories() {
		return jdbc.sql("SELECT id, name, contact, active, created_at FROM laboratory ORDER BY lower(name), id").query(this::mapLab).list();
	}

	public Optional<LaboratoryRow> laboratory(UUID id) {
		return jdbc.sql("SELECT id, name, contact, active, created_at FROM laboratory WHERE id = :id").param("id", id).query(this::mapLab)
				.optional();
	}

	public boolean laboratoryNameExists(String name, UUID except) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM laboratory WHERE lower(btrim(name)) = lower(btrim(:n)) AND id <> :e)")
				.param("n", name).param("e", except == null ? new UUID(0L, 0L) : except).query(Boolean.class).single();
	}

	public void insertLaboratory(UUID id, String name, String contact, UUID actor) {
		jdbc.sql("INSERT INTO laboratory (id, name, contact, created_by) VALUES (:id, :name, :contact, :by)")
				.param("id", id).param("name", name).param("contact", contact, Types.VARCHAR).param("by", actor).update();
	}

	public void updateLaboratory(UUID id, String name, String contact, boolean active) {
		jdbc.sql("UPDATE laboratory SET name = :name, contact = :contact, active = :active, updated_at = now() WHERE id = :id")
				.param("id", id).param("name", name).param("contact", contact, Types.VARCHAR).param("active", active).update();
	}

	public Optional<String> serviceName(UUID serviceId) {
		return jdbc.sql("SELECT name FROM service WHERE id = :id").param("id", serviceId).query(String.class).optional();
	}

	public List<CostReferenceRow> costReferences(UUID laboratoryId) {
		return jdbc.sql("""
				SELECT r.id, r.laboratory_id, r.service_id, s.name AS service_name, r.amount, r.reason, u.display_name AS actor_name, r.at
				FROM lab_cost_reference r JOIN service s ON s.id = r.service_id JOIN app_user u ON u.id = r.actor
				WHERE r.laboratory_id = :l ORDER BY r.at DESC, r.id DESC""").param("l", laboratoryId)
				.query((rs, n) -> new CostReferenceRow(rs.getObject("id", UUID.class), rs.getObject("laboratory_id", UUID.class),
						rs.getObject("service_id", UUID.class), rs.getString("service_name"), rs.getBigDecimal("amount"),
						rs.getString("reason"), rs.getString("actor_name"), instant(rs, "at")))
				.list();
	}

	public void insertCostReference(UUID id, UUID laboratoryId, UUID serviceId, BigDecimal amount, String reason, UUID actor) {
		jdbc.sql("INSERT INTO lab_cost_reference (id, laboratory_id, service_id, amount, reason, actor) VALUES (:id, :l, :s, :a, :r, :by)")
				.param("id", id).param("l", laboratoryId).param("s", serviceId).param("a", amount).param("r", reason, Types.VARCHAR)
				.param("by", actor).update();
	}

	public BalanceRow laboratoryBalance(UUID laboratoryId) {
		return jdbc.sql("SELECT cost_registered, paid, outstanding, unapplied_payments FROM laboratory_balance_v WHERE laboratory_id = :l")
				.param("l", laboratoryId)
				.query((rs, n) -> new BalanceRow(rs.getBigDecimal("cost_registered"), rs.getBigDecimal("paid"), rs.getBigDecimal("outstanding"),
						rs.getBigDecimal("unapplied_payments")))
				.single();
	}

	// ---- lab jobs --------------------------------------------------------------------------------------------------

	public Optional<WorkOrderRef> workOrder(UUID id) {
		return jdbc.sql("SELECT id, number FROM work_order WHERE id = :id").param("id", id)
				.query((rs, n) -> new WorkOrderRef(rs.getObject("id", UUID.class), rs.getString("number"))).optional();
	}

	public boolean itemBelongsToOrder(UUID itemId, UUID workOrderId) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM work_order_item WHERE id = :i AND order_id = :o)").param("i", itemId).param("o", workOrderId)
				.query(Boolean.class).single();
	}

	public void insertLabOrder(UUID id, UUID workOrderId, UUID itemId, UUID laboratoryId, String note, UUID actor) {
		jdbc.sql("INSERT INTO lab_order (id, work_order_id, work_order_item_id, laboratory_id, note, created_by) VALUES (:id, :w, :i, :l, :n, :by)")
				.param("id", id).param("w", workOrderId).param("i", itemId, Types.OTHER).param("l", laboratoryId).param("n", note, Types.VARCHAR)
				.param("by", actor).update();
	}

	/** Immutable log of the work order (RF-098): a generic NOTE, written in the same transaction as the job. Date and actor as other events. */
	public void insertOrderNote(UUID workOrderId, String reason, UUID actor) {
		jdbc.sql("INSERT INTO work_order_event (id, order_id, kind, reason, actor) VALUES (:id, :o, 'NOTE', :r, :a)")
				.param("id", UUID.randomUUID()).param("o", workOrderId).param("r", reason).param("a", actor).update();
	}

	public Optional<LabOrderRow> labOrder(UUID id) {
		return jdbc.sql(ORDER_SELECT + " WHERE o.id = :id").param("id", id).query(this::mapOrder).optional();
	}

	public List<LabOrderRow> labOrders(UUID laboratoryId, UUID workOrderId, LocalDate from, LocalDate to, int limit) {
		return jdbc.sql(ORDER_SELECT + "\n" + """
				 WHERE (CAST(:lab AS uuid) IS NULL OR o.laboratory_id = CAST(:lab AS uuid))
				   AND (CAST(:work AS uuid) IS NULL OR o.work_order_id = CAST(:work AS uuid))
				   AND (CAST(:from AS date) IS NULL OR o.created_at >= CAST(:from AS date))
				   AND (CAST(:to AS date) IS NULL OR o.created_at < CAST(:to AS date) + 1)
				 ORDER BY o.created_at DESC, o.id DESC LIMIT :limit""")
				.param("lab", laboratoryId, Types.OTHER).param("work", workOrderId, Types.OTHER).param("from", from, Types.DATE)
				.param("to", to, Types.DATE).param("limit", limit).query(this::mapOrder).list();
	}

	public List<LabOrderRow> labOrdersOfLaboratory(UUID laboratoryId) {
		return labOrders(laboratoryId, null, null, null, 1000);
	}

	/** Locks one lab job row ({@code SELECT ... FOR UPDATE}); callers lock several in ascending id order. */
	public Optional<UUID> lockLabOrder(UUID id) {
		return jdbc.sql("SELECT laboratory_id FROM lab_order WHERE id = :id FOR UPDATE").param("id", id)
				.query((rs, n) -> rs.getObject("laboratory_id", UUID.class)).optional();
	}

	public int currentVersion(UUID labOrderId) {
		return jdbc.sql("SELECT coalesce(max(version), 0) FROM lab_cost WHERE lab_order_id = :id").param("id", labOrderId).query(Integer.class)
				.single();
	}

	public void insertCost(UUID id, UUID labOrderId, int version, BigDecimal amount, String kind, String reason, UUID actor) {
		jdbc.sql("INSERT INTO lab_cost (id, lab_order_id, version, amount, kind, reason, actor) VALUES (:id, :o, :v, :a, :k, :r, :by)")
				.param("id", id).param("o", labOrderId).param("v", version).param("a", amount).param("k", kind).param("r", reason, Types.VARCHAR)
				.param("by", actor).update();
	}

	public List<CostRow> costs(Collection<UUID> labOrderIds) {
		if (labOrderIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("""
				SELECT c.lab_order_id, c.version, c.amount, c.kind, c.reason, u.display_name AS actor_name, c.at
				FROM lab_cost c JOIN app_user u ON u.id = c.actor WHERE c.lab_order_id IN (:ids) ORDER BY c.lab_order_id, c.version""")
				.param("ids", labOrderIds)
				.query((rs, n) -> new CostRow(rs.getObject("lab_order_id", UUID.class), rs.getInt("version"), rs.getBigDecimal("amount"),
						rs.getString("kind"), rs.getString("reason"), rs.getString("actor_name"), instant(rs, "at")))
				.list();
	}

	public Optional<LocalDate> currentDate(UUID labOrderId, String kind) {
		return jdbc.sql("""
				SELECT occurred_on FROM lab_order_date_event WHERE lab_order_id = :o AND kind = :k ORDER BY at DESC, id DESC LIMIT 1""")
				.param("o", labOrderId).param("k", kind).query(LocalDate.class).optional();
	}

	public void insertDateEvent(UUID id, UUID labOrderId, String kind, LocalDate on, LocalDate previous, String reason, UUID actor) {
		jdbc.sql("""
				INSERT INTO lab_order_date_event (id, lab_order_id, kind, occurred_on, previous_on, reason, actor)
				VALUES (:id, :o, :k, :on, :prev, :r, :by)""")
				.param("id", id).param("o", labOrderId).param("k", kind).param("on", on).param("prev", previous, Types.DATE)
				.param("r", reason, Types.VARCHAR).param("by", actor).update();
	}

	public List<DateEventRow> dateEvents(Collection<UUID> labOrderIds) {
		if (labOrderIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("""
				SELECT e.lab_order_id, e.kind, e.occurred_on, e.previous_on, e.reason, u.display_name AS actor_name, e.at
				FROM lab_order_date_event e JOIN app_user u ON u.id = e.actor WHERE e.lab_order_id IN (:ids) ORDER BY e.lab_order_id, e.at, e.id""")
				.param("ids", labOrderIds)
				.query((rs, n) -> new DateEventRow(rs.getObject("lab_order_id", UUID.class), rs.getString("kind"),
						rs.getObject("occurred_on", LocalDate.class), rs.getObject("previous_on", LocalDate.class), rs.getString("reason"),
						rs.getString("actor_name"), instant(rs, "at")))
				.list();
	}

	// ---- lab payments ----------------------------------------------------------------------------------------------

	/** Serializes every operation on one lab payment (same advisory lock as the database guards; re-entrant). */
	public void lockPayment(UUID paymentId) {
		jdbc.sql("SELECT payment_lock(:id)").param("id", paymentId).query((rs, n) -> 1).list();
	}

	public Optional<UUID> findPaymentIdByKey(UUID laboratoryId, String key) {
		return jdbc.sql("SELECT id FROM lab_payment WHERE laboratory_id = :l AND idempotency_key = :k").param("l", laboratoryId).param("k", key)
				.query((rs, n) -> rs.getObject("id", UUID.class)).optional();
	}

	/** Inserts the payment; false when the idempotency key already exists (a concurrent duplicate request). */
	public boolean insertPayment(UUID id, UUID laboratoryId, BigDecimal amount, Instant paidAt, UUID methodId, String reference, String note,
			String key, UUID actor) {
		return jdbc.sql("""
				INSERT INTO lab_payment (id, laboratory_id, amount, paid_at, method_id, reference, note, idempotency_key, created_by)
				VALUES (:id, :l, :amount, :paidAt, :method, :ref, :note, :key, :by)
				ON CONFLICT (laboratory_id, idempotency_key) DO NOTHING
				RETURNING id""")
				.param("id", id).param("l", laboratoryId).param("amount", amount).param("paidAt", odt(paidAt)).param("method", methodId)
				.param("ref", reference, Types.VARCHAR).param("note", note, Types.VARCHAR).param("key", key).param("by", actor)
				.query((rs, n) -> rs.getObject("id", UUID.class)).optional().isPresent();
	}

	public void insertAllocation(UUID id, UUID paymentId, UUID labOrderId, UUID laboratoryId, BigDecimal amount, UUID actor) {
		jdbc.sql("""
				INSERT INTO lab_payment_allocation (id, lab_payment_id, lab_order_id, laboratory_id, amount, created_by)
				VALUES (:id, :p, :o, :l, :a, :by)""")
				.param("id", id).param("p", paymentId).param("o", labOrderId).param("l", laboratoryId).param("a", amount).param("by", actor).update();
	}

	public void insertVoid(UUID id, UUID paymentId, String reason, UUID actor) {
		jdbc.sql("INSERT INTO lab_payment_void (id, lab_payment_id, reason, actor) VALUES (:id, :p, :r, :by)")
				.param("id", id).param("p", paymentId).param("r", reason).param("by", actor).update();
	}

	/** Outstanding of a lab job (current cost minus active allocations), read after the job row is locked. */
	public BigDecimal outstanding(UUID labOrderId) {
		return jdbc.sql("SELECT outstanding FROM lab_order_balance_v WHERE lab_order_id = :id").param("id", labOrderId)
				.query(BigDecimal.class).single();
	}

	public Optional<PaymentRow> payment(UUID id) {
		return jdbc.sql(PAYMENT_SELECT + " WHERE p.id = :id").param("id", id).query(this::mapPayment).optional();
	}

	/** Payments newest first; voided ones are included unless {@code includeVoided} is false (the default of the API is to show them). */
	public List<PaymentRow> payments(UUID laboratoryId, boolean includeVoided, int limit) {
		return jdbc.sql(PAYMENT_SELECT + " WHERE (CAST(:l AS uuid) IS NULL OR p.laboratory_id = CAST(:l AS uuid)) AND (CAST(:all AS boolean) OR NOT b.voided)"
				+ " ORDER BY p.paid_at DESC, p.id DESC LIMIT :limit")
				.param("l", laboratoryId, Types.OTHER).param("all", includeVoided).param("limit", limit).query(this::mapPayment).list();
	}

	public List<AllocationRow> allocations(Collection<UUID> paymentIds) {
		if (paymentIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("SELECT lab_payment_id, lab_order_id, amount FROM lab_payment_allocation WHERE lab_payment_id IN (:ids) ORDER BY created_at, id")
				.param("ids", paymentIds)
				.query((rs, n) -> new AllocationRow(rs.getObject("lab_payment_id", UUID.class), rs.getObject("lab_order_id", UUID.class),
						rs.getBigDecimal("amount")))
				.list();
	}

	// ---- mapping ---------------------------------------------------------------------------------------------------

	private static OffsetDateTime odt(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private LaboratoryRow mapLab(ResultSet rs, int n) throws SQLException {
		return new LaboratoryRow(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("contact"), rs.getBoolean("active"),
				instant(rs, "created_at"));
	}

	private LabOrderRow mapOrder(ResultSet rs, int n) throws SQLException {
		return new LabOrderRow(rs.getObject("id", UUID.class), rs.getObject("work_order_id", UUID.class), rs.getString("work_order_number"),
				rs.getObject("work_order_item_id", UUID.class), rs.getObject("laboratory_id", UUID.class), rs.getString("laboratory_name"),
				rs.getString("note"), rs.getObject("requested_on", LocalDate.class), rs.getObject("received_on", LocalDate.class),
				rs.getObject("delivered_on", LocalDate.class), rs.getBigDecimal("cost"), rs.getBigDecimal("paid"),
				rs.getString("created_by_name"), instant(rs, "created_at"));
	}

	private PaymentRow mapPayment(ResultSet rs, int n) throws SQLException {
		return new PaymentRow(rs.getObject("id", UUID.class), rs.getString("number"), rs.getObject("laboratory_id", UUID.class),
				rs.getBigDecimal("amount"), instant(rs, "paid_at"), rs.getObject("method_id", UUID.class), rs.getString("method_label"),
				rs.getString("reference"), rs.getString("note"), rs.getBoolean("voided"), rs.getString("void_reason"),
				rs.getString("voided_by_name"), instant(rs, "voided_at"), rs.getBigDecimal("applied"), rs.getBigDecimal("unapplied"),
				rs.getString("created_by_name"), instant(rs, "created_at"));
	}
}
