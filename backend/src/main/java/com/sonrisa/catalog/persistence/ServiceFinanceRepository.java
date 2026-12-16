package com.sonrisa.catalog.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL access to the finance extension of the catalog: {@code service_price} (tariff history) and the classification of a service. */
@Repository
public class ServiceFinanceRepository {

	public record PriceRow(UUID id, UUID serviceId, String priceType, BigDecimal amount, String status, LocalDate validFrom,
			String reason, String proposedByName, Instant proposedAt, String decidedByName, Instant decidedAt,
			String decisionReason) {
	}

	public record ClassificationRow(UUID serviceId, UUID parentServiceId, String categoryCode) {
	}

	private static final String PRICE_SELECT = """
			SELECT p.id, p.service_id, p.price_type, p.amount, p.status, p.valid_from, p.reason, pu.display_name AS proposed_by_name,
			       p.proposed_at, du.display_name AS decided_by_name, p.decided_at, p.decision_reason
			FROM service_price p JOIN app_user pu ON pu.id = p.proposed_by LEFT JOIN app_user du ON du.id = p.decided_by""";

	private final JdbcClient jdbc;

	ServiceFinanceRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ---- tariffs ---------------------------------------------------------------------------------------------------

	public List<PriceRow> history(UUID serviceId) {
		return jdbc.sql(PRICE_SELECT + " WHERE p.service_id = :s ORDER BY p.valid_from DESC, p.proposed_at DESC, p.id DESC")
				.param("s", serviceId).query(this::mapPrice).list();
	}

	public Optional<PriceRow> findPrice(UUID serviceId, UUID priceId) {
		return jdbc.sql(PRICE_SELECT + " WHERE p.service_id = :s AND p.id = :id").param("s", serviceId).param("id", priceId)
				.query(this::mapPrice).optional();
	}

	/** Locks the row of the tariff being decided so two decisions cannot race. */
	public Optional<String> lockStatus(UUID serviceId, UUID priceId) {
		return jdbc.sql("SELECT status FROM service_price WHERE service_id = :s AND id = :id FOR UPDATE").param("s", serviceId)
				.param("id", priceId).query(String.class).optional();
	}

	public void insertProposal(UUID id, UUID serviceId, String priceType, BigDecimal amount, LocalDate validFrom, String reason,
			UUID proposedBy) {
		jdbc.sql("""
				INSERT INTO service_price (id, service_id, price_type, amount, status, valid_from, reason, proposed_by)
				VALUES (:id, :s, :t, :a, 'PENDIENTE_VALIDACION', :from, :reason, :by)""")
				.param("id", id).param("s", serviceId).param("t", priceType).param("a", amount).param("from", validFrom)
				.param("reason", reason).param("by", proposedBy).update();
	}

	/** A tariff born already validated: either validated by its proposer or the record of a direct catalog update. */
	public void insertValidated(UUID id, UUID serviceId, String priceType, BigDecimal amount, LocalDate validFrom, String reason,
			UUID actor) {
		jdbc.sql("""
				INSERT INTO service_price (id, service_id, price_type, amount, status, valid_from, reason, proposed_by, decided_by,
				                           decided_at)
				VALUES (:id, :s, :t, :a, 'VALIDADA', :from, :reason, :by, :by, clock_timestamp())""")
				.param("id", id).param("s", serviceId).param("t", priceType, java.sql.Types.VARCHAR).param("a", amount)
				.param("from", validFrom).param("reason", reason).param("by", actor).update();
	}

	public void decide(UUID priceId, String status, UUID decidedBy, String decisionReason) {
		jdbc.sql("""
				UPDATE service_price SET status = :st, decided_by = :by, decided_at = clock_timestamp(), decision_reason = :reason
				WHERE id = :id""")
				.param("st", status).param("by", decidedBy).param("reason", decisionReason, java.sql.Types.VARCHAR)
				.param("id", priceId).update();
	}

	/** The tariff in force on {@code today}: the latest VALIDADA whose validity has started. */
	public Optional<PriceRow> current(UUID serviceId, LocalDate today) {
		return jdbc.sql(PRICE_SELECT + "\n" + """
				 WHERE p.service_id = :s AND p.status = 'VALIDADA' AND p.valid_from <= :today
				 ORDER BY p.valid_from DESC, p.decided_at DESC, p.id DESC LIMIT 1""")
				.param("s", serviceId).param("today", today).query(this::mapPrice).optional();
	}

	public List<PriceRow> currentOf(Collection<UUID> serviceIds, LocalDate today) {
		if (serviceIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql(PRICE_SELECT + "\n" + """
				 WHERE p.id IN (SELECT DISTINCT ON (c.service_id) c.id FROM service_price c
				                WHERE c.service_id IN (:ids) AND c.status = 'VALIDADA' AND c.valid_from <= :today
				                ORDER BY c.service_id, c.valid_from DESC, c.decided_at DESC, c.id DESC)""")
				.param("ids", serviceIds).param("today", today).query(this::mapPrice).list();
	}

	public java.util.Map<UUID, Integer> pendingCounts(Collection<UUID> serviceIds) {
		java.util.Map<UUID, Integer> counts = new java.util.HashMap<>();
		if (serviceIds.isEmpty()) {
			return counts;
		}
		jdbc.sql("""
				SELECT service_id, count(*) AS n FROM service_price
				WHERE service_id IN (:ids) AND status = 'PENDIENTE_VALIDACION' GROUP BY service_id""")
				.param("ids", serviceIds).query((rs, i) -> {
					counts.put(rs.getObject("service_id", UUID.class), rs.getInt("n"));
					return 0;
				}).list();
		return counts;
	}

	/** Keeps the compatibility columns of the existing catalog screen in step with the tariff in force. */
	public void syncReference(UUID serviceId, String priceType, BigDecimal amount) {
		jdbc.sql("UPDATE service SET price_type = :t, reference_price = :a, updated_at = now() WHERE id = :id")
				.param("t", priceType, java.sql.Types.VARCHAR).param("a", amount).param("id", serviceId).update();
	}

	// ---- classification --------------------------------------------------------------------------------------------

	public List<ClassificationRow> classifications(Collection<UUID> serviceIds) {
		if (serviceIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("""
				SELECT s.id, s.parent_service_id, c.code FROM service s LEFT JOIN service_category c ON c.id = s.category_id
				WHERE s.id IN (:ids)""").param("ids", serviceIds)
				.query((rs, i) -> new ClassificationRow(rs.getObject("id", UUID.class),
						rs.getObject("parent_service_id", UUID.class), rs.getString("code")))
				.list();
	}

	public Optional<UUID> parentOf(UUID serviceId) {
		return jdbc.sql("SELECT parent_service_id FROM service WHERE id = :id").param("id", serviceId)
				.query((rs, i) -> rs.getObject("parent_service_id", UUID.class)).optional().filter(java.util.Objects::nonNull);
	}

	public boolean hasChildren(UUID serviceId) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM service WHERE parent_service_id = :id)").param("id", serviceId)
				.query(Boolean.class).single();
	}

	public void classify(UUID serviceId, UUID categoryId, UUID parentServiceId) {
		jdbc.sql("UPDATE service SET category_id = :c, parent_service_id = :p, updated_at = now() WHERE id = :id")
				.param("c", categoryId, java.sql.Types.OTHER).param("p", parentServiceId, java.sql.Types.OTHER)
				.param("id", serviceId).update();
	}

	private PriceRow mapPrice(ResultSet rs, int row) throws SQLException {
		OffsetDateTime decidedAt = rs.getObject("decided_at", OffsetDateTime.class);
		return new PriceRow(rs.getObject("id", UUID.class), rs.getObject("service_id", UUID.class), rs.getString("price_type"),
				rs.getBigDecimal("amount"), rs.getString("status"), rs.getObject("valid_from", LocalDate.class),
				rs.getString("reason"), rs.getString("proposed_by_name"),
				rs.getObject("proposed_at", OffsetDateTime.class).toInstant(), rs.getString("decided_by_name"),
				decidedAt == null ? null : decidedAt.toInstant(), rs.getString("decision_reason"));
	}
}
