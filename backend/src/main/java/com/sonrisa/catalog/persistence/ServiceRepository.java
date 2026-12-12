package com.sonrisa.catalog.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.catalog.domain.ServiceEntry;

/** SQL access to the {@code service} table. */
@Repository
public class ServiceRepository {

	private static final String COLUMNS = """
			id, name, description, category, suggested_duration_minutes, price_type, reference_price, active,
			created_at, updated_at""";

	private final JdbcClient jdbc;

	ServiceRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<ServiceEntry> findAll(Boolean active) {
		String where = active == null ? "" : " WHERE active = :active";
		var spec = jdbc.sql("SELECT " + COLUMNS + " FROM service" + where
				+ " ORDER BY lower(category) NULLS LAST, lower(name), id");
		if (active != null) {
			spec = spec.param("active", active);
		}
		return spec.query(this::map).list();
	}

	public Optional<ServiceEntry> find(UUID id) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM service WHERE id = :id").param("id", id)
				.query(this::map).optional();
	}

	public List<ServiceEntry> findByIds(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("SELECT " + COLUMNS + " FROM service WHERE id IN (:ids)").param("ids", ids)
				.query(this::map).list();
	}

	/** True when another service (not {@code exceptId}) already uses the normalized name. */
	public boolean nameKeyExists(String nameKey, UUID exceptId) {
		UUID except = exceptId == null ? new UUID(0L, 0L) : exceptId;
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM service WHERE name_key = :key AND id <> :except)")
				.param("key", nameKey).param("except", except).query(Boolean.class).single();
	}

	public void insert(ServiceEntry s, String nameKey) {
		jdbc.sql("""
				INSERT INTO service (id, name, name_key, description, category, suggested_duration_minutes,
				                     price_type, reference_price, active)
				VALUES (:id, :name, :key, :description, :category, :duration, :priceType, :price, true)""")
				.param("id", s.id())
				.param("name", s.name())
				.param("key", nameKey)
				.param("description", s.description())
				.param("category", s.category())
				.param("duration", s.suggestedDurationMinutes(), java.sql.Types.INTEGER)
				.param("priceType", s.priceType())
				.param("price", s.referencePrice(), java.sql.Types.NUMERIC)
				.update();
	}

	public int update(ServiceEntry s, String nameKey) {
		return jdbc.sql("""
				UPDATE service SET name = :name, name_key = :key, description = :description, category = :category,
				       suggested_duration_minutes = :duration, price_type = :priceType, reference_price = :price,
				       updated_at = now()
				WHERE id = :id""")
				.param("id", s.id())
				.param("name", s.name())
				.param("key", nameKey)
				.param("description", s.description())
				.param("category", s.category())
				.param("duration", s.suggestedDurationMinutes(), java.sql.Types.INTEGER)
				.param("priceType", s.priceType())
				.param("price", s.referencePrice(), java.sql.Types.NUMERIC)
				.update();
	}

	public int setActive(UUID id, boolean active) {
		return jdbc.sql("UPDATE service SET active = :active, updated_at = now() WHERE id = :id")
				.param("id", id).param("active", active).update();
	}

	private ServiceEntry map(ResultSet rs, int row) throws SQLException {
		int duration = rs.getInt("suggested_duration_minutes");
		Integer suggested = rs.wasNull() ? null : duration;
		BigDecimal price = rs.getBigDecimal("reference_price");
		return new ServiceEntry(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("description"),
				rs.getString("category"), suggested, rs.getString("price_type"), price, rs.getBoolean("active"),
				rs.getObject("created_at", OffsetDateTime.class).toInstant(),
				rs.getObject("updated_at", OffsetDateTime.class).toInstant());
	}
}
