package com.sonrisa.finance.expenses.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL access to the expenses (V24). Explicit SQL; the database enforces immutability, one cash movement per origin and the guards. */
@Repository
public class ExpenseRepository {

	public record CategoryRow(UUID id, String code, String label, boolean active, Instant createdAt) {
	}

	public record ExpenseRow(UUID id, String number, LocalDate expenseDate, String concept, UUID categoryId, String categoryLabel,
			BigDecimal amount, UUID methodId, String methodLabel, String responsibleName, String supplierName, String note,
			String createdByName, Instant createdAt, boolean voided, String voidReason, String voidedByName, Instant voidedAt,
			UUID attachmentFileId, String attachmentName, String attachmentType, Long attachmentSize, Instant attachmentAt) {
	}

	private static final String SELECT = """
			SELECT e.id, e.number, e.expense_date, e.concept, e.category_id, c.label AS category_label, e.amount, e.method_id,
			       m.label AS method_label, e.responsible_name, e.supplier_name, e.note, u.display_name AS created_by_name, e.created_at,
			       (v.id IS NOT NULL) AS voided, v.reason AS void_reason, vu.display_name AS voided_by_name, v.at AS voided_at,
			       a.file_id AS attachment_file_id, f.original_name AS attachment_name, f.content_type AS attachment_type,
			       f.size_bytes AS attachment_size, a.at AS attachment_at
			FROM expense e
			JOIN expense_category c ON c.id = e.category_id
			JOIN payment_method m ON m.id = e.method_id
			JOIN app_user u ON u.id = e.created_by
			LEFT JOIN expense_void v ON v.expense_id = e.id
			LEFT JOIN app_user vu ON vu.id = v.actor
			LEFT JOIN expense_attachment a ON a.expense_id = e.id
			LEFT JOIN stored_file f ON f.id = a.file_id""";

	private final JdbcClient jdbc;

	ExpenseRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ---- categories ------------------------------------------------------------------------------------------------

	public List<CategoryRow> categories() {
		return jdbc.sql("SELECT id, code, label, active, created_at FROM expense_category ORDER BY lower(label), id").query(this::mapCategory).list();
	}

	public Optional<CategoryRow> category(UUID id) {
		return jdbc.sql("SELECT id, code, label, active, created_at FROM expense_category WHERE id = :id").param("id", id)
				.query(this::mapCategory).optional();
	}

	public boolean categoryCodeExists(String code) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM expense_category WHERE code = :c)").param("c", code).query(Boolean.class).single();
	}

	public boolean categoryLabelExists(String label, UUID except) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM expense_category WHERE lower(btrim(label)) = lower(btrim(:l)) AND id <> :e)")
				.param("l", label).param("e", except == null ? new UUID(0L, 0L) : except).query(Boolean.class).single();
	}

	public void insertCategory(UUID id, String code, String label, UUID actor) {
		jdbc.sql("INSERT INTO expense_category (id, code, label, created_by) VALUES (:id, :code, :label, :by)")
				.param("id", id).param("code", code).param("label", label).param("by", actor).update();
	}

	public void updateCategory(UUID id, String label, boolean active) {
		jdbc.sql("UPDATE expense_category SET label = :label, active = :active, updated_at = now() WHERE id = :id")
				.param("id", id).param("label", label).param("active", active).update();
	}

	// ---- expenses --------------------------------------------------------------------------------------------------

	public Optional<UUID> findIdByKey(String key) {
		return jdbc.sql("SELECT id FROM expense WHERE idempotency_key = :k").param("k", key)
				.query((rs, n) -> rs.getObject("id", UUID.class)).optional();
	}

	/** Inserts the expense; false when the idempotency key already exists (a concurrent duplicate request). */
	public boolean insertExpense(UUID id, LocalDate date, String concept, UUID categoryId, BigDecimal amount, UUID methodId,
			String responsible, String supplier, String note, String key, UUID actor) {
		return jdbc.sql("""
				INSERT INTO expense (id, expense_date, concept, category_id, amount, method_id, responsible_name, supplier_name, note,
				                     idempotency_key, created_by)
				VALUES (:id, :date, :concept, :category, :amount, :method, :resp, :supplier, :note, :key, :by)
				ON CONFLICT (idempotency_key) DO NOTHING
				RETURNING id""")
				.param("id", id).param("date", date).param("concept", concept).param("category", categoryId).param("amount", amount)
				.param("method", methodId).param("resp", responsible).param("supplier", supplier, Types.VARCHAR)
				.param("note", note, Types.VARCHAR).param("key", key).param("by", actor)
				.query((rs, n) -> rs.getObject("id", UUID.class)).optional().isPresent();
	}

	public Optional<ExpenseRow> expense(UUID id) {
		return jdbc.sql(SELECT + " WHERE e.id = :id").param("id", id).query(this::mapExpense).optional();
	}

	/** Locks the expense row so a void and an attachment cannot interleave. */
	public boolean lockExpense(UUID id) {
		return jdbc.sql("SELECT id FROM expense WHERE id = :id FOR UPDATE").param("id", id).query((rs, n) -> 1).optional().isPresent();
	}

	public List<ExpenseRow> expenses(LocalDate from, LocalDate to, UUID categoryId, boolean includeVoided, int limit) {
		return jdbc.sql(SELECT + "\n" + """
				 WHERE (CAST(:from AS date) IS NULL OR e.expense_date >= CAST(:from AS date))
				   AND (CAST(:to AS date) IS NULL OR e.expense_date <= CAST(:to AS date))
				   AND (CAST(:category AS uuid) IS NULL OR e.category_id = CAST(:category AS uuid))
				   AND (:includeVoided OR v.id IS NULL)
				 ORDER BY e.expense_date DESC, e.created_at DESC, e.id DESC LIMIT :limit""")
				.param("from", from, Types.DATE).param("to", to, Types.DATE).param("category", categoryId, Types.OTHER)
				.param("includeVoided", includeVoided).param("limit", limit).query(this::mapExpense).list();
	}

	public void insertVoid(UUID id, UUID expenseId, String reason, UUID actor) {
		jdbc.sql("INSERT INTO expense_void (id, expense_id, reason, actor) VALUES (:id, :expense, :reason, :actor)")
				.param("id", id).param("expense", expenseId).param("reason", reason).param("actor", actor).update();
	}

	public void insertAttachment(UUID id, UUID expenseId, UUID fileId, UUID actor) {
		jdbc.sql("INSERT INTO expense_attachment (id, expense_id, file_id, actor) VALUES (:id, :expense, :file, :actor)")
				.param("id", id).param("expense", expenseId).param("file", fileId).param("actor", actor).update();
	}

	// ---- mapping ---------------------------------------------------------------------------------------------------

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	private CategoryRow mapCategory(ResultSet rs, int n) throws SQLException {
		return new CategoryRow(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("label"), rs.getBoolean("active"),
				instant(rs, "created_at"));
	}

	private ExpenseRow mapExpense(ResultSet rs, int n) throws SQLException {
		long size = rs.getLong("attachment_size");
		Long attachmentSize = rs.wasNull() ? null : size;
		return new ExpenseRow(rs.getObject("id", UUID.class), rs.getString("number"), rs.getObject("expense_date", LocalDate.class),
				rs.getString("concept"), rs.getObject("category_id", UUID.class), rs.getString("category_label"), rs.getBigDecimal("amount"),
				rs.getObject("method_id", UUID.class), rs.getString("method_label"), rs.getString("responsible_name"),
				rs.getString("supplier_name"), rs.getString("note"), rs.getString("created_by_name"), instant(rs, "created_at"),
				rs.getBoolean("voided"), rs.getString("void_reason"), rs.getString("voided_by_name"), instant(rs, "voided_at"),
				rs.getObject("attachment_file_id", UUID.class), rs.getString("attachment_name"), rs.getString("attachment_type"),
				attachmentSize, instant(rs, "attachment_at"));
	}
}
