package com.sonrisa.finance.catalog.persistence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.sonrisa.finance.catalog.application.ServiceCategoryService.CategoryView;

/** SQL access to {@code service_category}. */
@Repository
public class ServiceCategoryRepository {

	private final JdbcClient jdbc;

	ServiceCategoryRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<CategoryView> findAll() {
		return jdbc.sql("SELECT id, code, label, active, created_at FROM service_category ORDER BY lower(label), id")
				.query(this::map).list();
	}

	public Optional<CategoryView> find(UUID id) {
		return jdbc.sql("SELECT id, code, label, active, created_at FROM service_category WHERE id = :id").param("id", id)
				.query(this::map).optional();
	}

	public Optional<CategoryView> findByCode(String code) {
		return jdbc.sql("SELECT id, code, label, active, created_at FROM service_category WHERE code = :c").param("c", code)
				.query(this::map).optional();
	}

	public boolean labelExists(String label, UUID except) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM service_category WHERE lower(btrim(label)) = lower(btrim(:l)) AND id <> :e)")
				.param("l", label).param("e", except == null ? new UUID(0L, 0L) : except).query(Boolean.class).single();
	}

	public boolean codeExists(String code) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM service_category WHERE code = :c)").param("c", code)
				.query(Boolean.class).single();
	}

	public void insert(UUID id, String code, String label, UUID actor) {
		jdbc.sql("INSERT INTO service_category (id, code, label, created_by) VALUES (:id, :code, :label, :by)")
				.param("id", id).param("code", code).param("label", label).param("by", actor).update();
	}

	public void update(UUID id, String label, boolean active) {
		jdbc.sql("UPDATE service_category SET label = :label, active = :active, updated_at = now() WHERE id = :id")
				.param("id", id).param("label", label).param("active", active).update();
	}

	private CategoryView map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new CategoryView(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("label"),
				rs.getBoolean("active"), rs.getObject("created_at", OffsetDateTime.class).toInstant());
	}
}
