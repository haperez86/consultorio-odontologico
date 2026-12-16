package com.sonrisa.finance.orders.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL access to the work orders (V22). Everything is explicit SQL; the database enforces the invariants. */
@Repository
public class OrderRepository {

	public record OrderRow(UUID id, String number, UUID patientId, UUID treatmentPlanId, UUID treatmentItemId, String treatmentItemName,
			String description,
			String status, String source, String externalRef, Instant impressionTakenAt, Instant sentToLabAt, Instant receivedFromLabAt,
			LocalDate expectedDeliveryOn, Instant deliveredAt, String deliveredByName, String receivedByName, String createdByName,
			Instant createdAt) {
	}

	public record ItemRow(UUID id, UUID orderId, UUID serviceId, String serviceName, String description, int quantity,
			BigDecimal unitAmount, BigDecimal referenceAmount, String priceSource, String customReason) {
	}

	public record AdjustmentRow(UUID id, UUID orderId, String kind, BigDecimal amount, String reason, String actorName, Instant at) {
	}

	public record EventRow(UUID orderId, String kind, String fromStatus, String toStatus, String reason, String disposition,
			String actorName, Instant occurredAt, Instant at) {
	}

	public record TreatmentLink(UUID recordId, UUID planId, UUID itemId) {
	}

	public record NewItem(UUID id, int seq, UUID serviceId, String description, int quantity, BigDecimal unitAmount,
			BigDecimal referenceAmount, String priceSource, String customReason) {
	}

	private static final String ORDER_SELECT = """
			SELECT o.id, o.number, o.patient_id, o.treatment_plan_id, o.treatment_item_id, ti.description AS treatment_item_name, o.description, o.status, o.source,
			       o.external_ref, o.impression_taken_at, o.sent_to_lab_at, o.received_from_lab_at, o.expected_delivery_on,
			       o.delivered_at, o.delivered_by_name, o.received_by_name, u.display_name AS created_by_name, o.created_at
			FROM work_order o JOIN app_user u ON u.id = o.created_by
			LEFT JOIN treatment_item ti ON ti.id = o.treatment_item_id""";

	private final JdbcClient jdbc;

	OrderRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ---- reads -----------------------------------------------------------------------------------------------------

	public Optional<OrderRow> find(UUID id) {
		return jdbc.sql(ORDER_SELECT + " WHERE o.id = :id").param("id", id).query(this::mapOrder).optional();
	}

	/** Locks the order row: transitions, adjustments and (F2) payment allocations on one order are serialized. */
	public Optional<OrderRow> lock(UUID id) {
		Optional<UUID> locked = jdbc.sql("SELECT id FROM work_order WHERE id = :id FOR UPDATE").param("id", id)
				.query((rs, n) -> rs.getObject("id", UUID.class)).optional();
		return locked.flatMap(this::find);
	}

	public Optional<UUID> findIdByKey(UUID patientId, String key) {
		return jdbc.sql("SELECT id FROM work_order WHERE patient_id = :p AND idempotency_key = :k").param("p", patientId)
				.param("k", key).query((rs, n) -> rs.getObject("id", UUID.class)).optional();
	}

	public List<UUID> list(UUID patientId, String status, int limit) {
		StringBuilder sql = new StringBuilder("SELECT id FROM work_order WHERE true");
		if (patientId != null) {
			sql.append(" AND patient_id = :patient");
		}
		if (status != null) {
			sql.append(" AND status = :status");
		}
		sql.append(" ORDER BY created_at DESC, id DESC LIMIT :limit");
		var spec = jdbc.sql(sql.toString()).param("limit", limit);
		if (patientId != null) {
			spec = spec.param("patient", patientId);
		}
		if (status != null) {
			spec = spec.param("status", status);
		}
		return spec.query((rs, n) -> rs.getObject("id", UUID.class)).list();
	}

	public List<OrderRow> findAll(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return jdbc.sql(ORDER_SELECT + " WHERE o.id IN (:ids)").param("ids", ids).query(this::mapOrder).list();
	}

	public List<ItemRow> items(Collection<UUID> orderIds) {
		if (orderIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("""
				SELECT i.id, i.order_id, i.service_id, s.name AS service_name, i.description, i.quantity, i.unit_amount,
				       i.reference_amount, i.price_source, i.custom_reason
				FROM work_order_item i LEFT JOIN service s ON s.id = i.service_id
				WHERE i.order_id IN (:ids) ORDER BY i.order_id, i.seq""").param("ids", orderIds)
				.query((rs, n) -> new ItemRow(rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
						rs.getObject("service_id", UUID.class), rs.getString("service_name"), rs.getString("description"),
						rs.getInt("quantity"), rs.getBigDecimal("unit_amount"), rs.getBigDecimal("reference_amount"),
						rs.getString("price_source"), rs.getString("custom_reason")))
				.list();
	}

	public List<AdjustmentRow> adjustments(Collection<UUID> orderIds) {
		if (orderIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("""
				SELECT a.id, a.order_id, a.kind, a.amount, a.reason, u.display_name, a.at
				FROM work_order_adjustment a JOIN app_user u ON u.id = a.actor
				WHERE a.order_id IN (:ids) ORDER BY a.order_id, a.at, a.id""").param("ids", orderIds)
				.query((rs, n) -> new AdjustmentRow(rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
						rs.getString("kind"), rs.getBigDecimal("amount"), rs.getString("reason"), rs.getString("display_name"),
						instant(rs, "at")))
				.list();
	}

	public List<EventRow> events(Collection<UUID> orderIds) {
		if (orderIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("""
				SELECT e.order_id, e.kind, e.from_status, e.to_status, e.reason, e.disposition, u.display_name, e.occurred_at, e.at
				FROM work_order_event e JOIN app_user u ON u.id = e.actor
				WHERE e.order_id IN (:ids) ORDER BY e.order_id, e.at, e.id""").param("ids", orderIds)
				.query((rs, n) -> new EventRow(rs.getObject("order_id", UUID.class), rs.getString("kind"),
						rs.getString("from_status"), rs.getString("to_status"), rs.getString("reason"), rs.getString("disposition"),
						rs.getString("display_name"), instant(rs, "occurred_at"), instant(rs, "at")))
				.list();
	}

	/** The value in force of the order: items plus or minus adjustments (view work_order_value_v). */
	public BigDecimal agreedAmount(UUID orderId) {
		return jdbc.sql("SELECT agreed_amount FROM work_order_value_v WHERE order_id = :id").param("id", orderId)
				.query(BigDecimal.class).single();
	}

	/** The treatment item, only if it belongs to the clinical record of {@code patientId}. */
	public Optional<TreatmentLink> treatmentLink(UUID patientId, UUID itemId) {
		return jdbc.sql("""
				SELECT i.record_id, i.plan_id, i.id FROM treatment_item i JOIN clinical_record r ON r.id = i.record_id
				WHERE i.id = :item AND r.patient_id = :patient""").param("item", itemId).param("patient", patientId)
				.query((rs, n) -> new TreatmentLink(rs.getObject("record_id", UUID.class), rs.getObject("plan_id", UUID.class),
						rs.getObject("id", UUID.class)))
				.optional();
	}

	// ---- writes ----------------------------------------------------------------------------------------------------

	/** Creates the order; empty when the idempotency key already exists (a concurrent duplicate request). */
	public Optional<String> insertOrder(UUID id, UUID patientId, TreatmentLink link, String description, String source,
			String externalRef, String idempotencyKey, LocalDate expectedDeliveryOn, UUID createdBy) {
		return jdbc.sql("""
				INSERT INTO work_order (id, patient_id, record_id, treatment_plan_id, treatment_item_id, description, source,
				                        external_ref, idempotency_key, expected_delivery_on, created_by)
				VALUES (:id, :patient, :record, :plan, :item, :description, :source, :ext, :key, :expected, :by)
				ON CONFLICT (patient_id, idempotency_key) DO NOTHING
				RETURNING number""")
				.param("id", id).param("patient", patientId)
				.param("record", link == null ? null : link.recordId(), Types.OTHER)
				.param("plan", link == null ? null : link.planId(), Types.OTHER)
				.param("item", link == null ? null : link.itemId(), Types.OTHER)
				.param("description", description).param("source", source).param("ext", externalRef, Types.VARCHAR)
				.param("key", idempotencyKey).param("expected", expectedDeliveryOn, Types.DATE).param("by", createdBy)
				.query(String.class).optional();
	}

	public void insertItem(UUID orderId, NewItem item) {
		jdbc.sql("""
				INSERT INTO work_order_item (id, order_id, seq, service_id, description, quantity, unit_amount, reference_amount,
				                             price_source, custom_reason)
				VALUES (:id, :order, :seq, :service, :description, :qty, :unit, :ref, :src, :reason)""")
				.param("id", item.id()).param("order", orderId).param("seq", item.seq())
				.param("service", item.serviceId(), Types.OTHER).param("description", item.description())
				.param("qty", item.quantity()).param("unit", item.unitAmount())
				.param("ref", item.referenceAmount(), Types.NUMERIC).param("src", item.priceSource())
				.param("reason", item.customReason(), Types.VARCHAR).update();
	}

	public void insertAdjustment(UUID id, UUID orderId, String kind, BigDecimal amount, String reason, UUID actor) {
		jdbc.sql("""
				INSERT INTO work_order_adjustment (id, order_id, kind, amount, reason, actor)
				VALUES (:id, :order, :kind, :amount, :reason, :actor)""")
				.param("id", id).param("order", orderId).param("kind", kind).param("amount", amount).param("reason", reason)
				.param("actor", actor).update();
	}

	public void insertEvent(UUID orderId, String kind, String fromStatus, String toStatus, String reason, String disposition,
			Instant occurredAt, UUID actor) {
		jdbc.sql("""
				INSERT INTO work_order_event (id, order_id, kind, from_status, to_status, reason, disposition, occurred_at, actor)
				VALUES (:id, :order, :kind, :from, :to, :reason, :disposition, :occurred, :actor)""")
				.param("id", UUID.randomUUID()).param("order", orderId).param("kind", kind)
				.param("from", fromStatus, Types.VARCHAR).param("to", toStatus, Types.VARCHAR)
				.param("reason", reason, Types.VARCHAR).param("disposition", disposition, Types.VARCHAR)
				.param("occurred", OffsetDateTime.ofInstant(occurredAt, java.time.ZoneOffset.UTC)).param("actor", actor).update();
	}

	/** Moves the order to {@code status}; every date or name passed as null keeps its current value. */
	public void updateState(UUID id, String status, Instant impressionTakenAt, Instant sentToLabAt, Instant receivedFromLabAt,
			LocalDate expectedDeliveryOn, Instant deliveredAt, String deliveredByName, String receivedByName) {
		jdbc.sql("""
				UPDATE work_order SET status = :status,
				       impression_taken_at = coalesce(:impression, impression_taken_at),
				       sent_to_lab_at = coalesce(:sent, sent_to_lab_at),
				       received_from_lab_at = coalesce(:received, received_from_lab_at),
				       expected_delivery_on = coalesce(:expected, expected_delivery_on),
				       delivered_at = coalesce(:delivered, delivered_at),
				       delivered_by_name = coalesce(:deliveredBy, delivered_by_name),
				       received_by_name = coalesce(:receivedBy, received_by_name)
				WHERE id = :id""")
				.param("id", id).param("status", status)
				.param("impression", odt(impressionTakenAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("sent", odt(sentToLabAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("received", odt(receivedFromLabAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("expected", expectedDeliveryOn, Types.DATE)
				.param("delivered", odt(deliveredAt), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("deliveredBy", deliveredByName, Types.VARCHAR).param("receivedBy", receivedByName, Types.VARCHAR).update();
	}

	// ---- mapping ---------------------------------------------------------------------------------------------------

	private static OffsetDateTime odt(Instant instant) {
		return instant == null ? null : OffsetDateTime.ofInstant(instant, java.time.ZoneOffset.UTC);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private OrderRow mapOrder(ResultSet rs, int row) throws SQLException {
		return new OrderRow(rs.getObject("id", UUID.class), rs.getString("number"), rs.getObject("patient_id", UUID.class),
				rs.getObject("treatment_plan_id", UUID.class), rs.getObject("treatment_item_id", UUID.class),
				rs.getString("treatment_item_name"), rs.getString("description"), rs.getString("status"), rs.getString("source"), rs.getString("external_ref"),
				instant(rs, "impression_taken_at"), instant(rs, "sent_to_lab_at"), instant(rs, "received_from_lab_at"),
				rs.getObject("expected_delivery_on", LocalDate.class), instant(rs, "delivered_at"),
				rs.getString("delivered_by_name"), rs.getString("received_by_name"), rs.getString("created_by_name"),
				instant(rs, "created_at"));
	}
}
