package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.sonrisa.support.AbstractIntegrationTest;

/**
 * Upgrade from V23 to V25 on a schema that already holds an order, a payment and its cash movement: nothing historical is touched or
 * invented, the expense and laboratory structures start empty and unseeded, the ASSISTANT receives no new permission, and the documented
 * manual rollbacks (V25 first, then V24) leave the schema as V23 so the migrations can be applied again. (A clean installation from V1 is
 * what every other integration test does.) Synthetic data only.
 */
@TestPropertySource(properties = { "spring.flyway.target=23", "sonrisa.test.real-professionals=true" })
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class FinanceV24V25MigrationTest extends AbstractIntegrationTest {

	private static final List<String> HISTORICAL = List.of("patient", "app_user", "app_role", "service", "work_order", "work_order_item",
			"payment_method", "payment", "payment_allocation", "cash_movement");
	private static final List<String> V24 = List.of("expense_category", "expense", "expense_void", "expense_attachment", "expense_status_v");
	private static final List<String> V25 = List.of("laboratory", "lab_cost_reference", "lab_order", "lab_order_date_event", "lab_cost", "lab_payment",
			"lab_payment_allocation", "lab_payment_void", "lab_cost_current_v", "lab_payment_allocation_active_v", "lab_order_balance_v",
			"lab_payment_balance_v", "laboratory_balance_v");

	@Autowired
	private Flyway flyway;
	@Autowired
	private DataSource dataSource;

	private void migrate(String target) {
		Flyway.configure().configuration(flyway.getConfiguration()).target(MigrationVersion.fromVersion(target)).load().migrate();
	}

	private String appliedVersion() {
		return jdbc.sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1").query(String.class).single();
	}

	private long count(String sql) {
		return jdbc.sql(sql).query(Long.class).single();
	}

	private boolean exists(String relation) {
		return jdbc.sql("SELECT to_regclass(:r) IS NOT NULL").param("r", relation).query(Boolean.class).single();
	}

	private String md5(String query) {
		return jdbc.sql("SELECT coalesce(md5(string_agg(t::text, '|' ORDER BY t::text)), '') FROM (" + query + ") t").query(String.class).single();
	}

	private List<String> fingerprints() {
		List<String> result = new ArrayList<>();
		for (String table : HISTORICAL) {
			result.add(table + "=" + md5("SELECT * FROM " + table));
		}
		result.add("permissions=" + md5("SELECT * FROM app_permission WHERE code NOT LIKE 'finance:expense:%' AND code NOT LIKE 'finance:lab:%'"));
		result.add("grants=" + md5("SELECT * FROM app_role_permission WHERE permission_code NOT LIKE 'finance:expense:%' AND permission_code NOT LIKE 'finance:lab:%'"));
		return result;
	}

	private void seedHistory() {
		UUID user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		UUID patient = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name, name_key, search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01', '3000000000', :u)""")
				.param("id", patient).param("n", "P" + patient.toString().substring(0, 8)).param("u", user).update();
		UUID order = UUID.randomUUID();
		jdbc.sql("INSERT INTO work_order (id, patient_id, description, idempotency_key, created_by) VALUES (:id, :p, 'Trabajo sintetico', 'k-1', :u)")
				.param("id", order).param("p", patient).param("u", user).update();
		jdbc.sql("""
				INSERT INTO work_order_item (id, order_id, seq, description, quantity, unit_amount, price_source, custom_reason)
				VALUES (gen_random_uuid(), :o, 1, 'Item sintetico', 1, 300, 'CUSTOM', 'Precio sintetico')""").param("o", order).update();
		UUID method = UUID.randomUUID();
		jdbc.sql("INSERT INTO payment_method (id, code, label, created_by) VALUES (:id, 'MEDIO_SINTETICO', 'Medio sintetico', :u)").param("id", method).param("u", user).update();
		UUID payment = UUID.randomUUID();
		jdbc.sql("""
				WITH p AS (INSERT INTO payment (id, patient_id, amount, paid_at, method_id, received_by, idempotency_key)
				           VALUES (:id, :pt, 100, now(), :m, :u, 'k-pay') RETURNING id, amount, method_id, paid_at, received_by)
				INSERT INTO cash_movement (id, direction, origin_type, origin_id, amount, method_id, occurred_at, created_by)
				SELECT gen_random_uuid(), 'IN', 'PAYMENT', id, amount, method_id, paid_at, received_by FROM p""")
				.param("id", payment).param("pt", patient).param("m", method).param("u", user).update();
	}

	private List<String> rollbackStatements(String file) throws Exception {
		List<String> statements = new ArrayList<>();
		boolean inBlock = false;
		for (String line : Files.readAllLines(Path.of("src/main/resources/db/migration/" + file))) {
			if (line.startsWith("-- ROLLBACK")) {
				inBlock = true;
				continue;
			}
			if (inBlock && line.startsWith("--   ")) {
				statements.add(line.substring(5));
			}
		}
		return statements;
	}

	private void run(List<String> statements) throws Exception {
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			for (String sql : statements) {
				statement.execute(sql);
			}
		}
	}

	@Test
	void upgradingFromV23LeavesEveryHistoricalRowIdenticalAndTheNewStructuresEmptyUnseededAndWithoutAssistantAccess() {
		seedHistory();
		assertThat(appliedVersion()).isEqualTo("23");
		assertThat(exists("expense")).isFalse();
		assertThat(exists("laboratory")).isFalse();
		List<String> before = fingerprints();

		migrate("25");

		assertThat(appliedVersion()).isEqualTo("25");
		assertThat(fingerprints()).as("orders, payments, cash and the pre-existing permissions are untouched").isEqualTo(before);
		for (String relation : List.of("expense_category", "expense", "expense_void", "expense_attachment", "laboratory", "lab_cost_reference", "lab_order",
				"lab_order_date_event", "lab_cost", "lab_payment", "lab_payment_allocation", "lab_payment_void")) {
			assertThat(exists(relation)).as(relation).isTrue();
			assertThat(jdbc.sql("SELECT count(*) FROM " + relation).query(Long.class).single()).as("no backfill or seed of " + relation).isZero();
		}
		assertThat(jdbc.sql("SELECT 'GA-' || lpad(nextval('expense_number_seq')::text, 6, '0')").query(String.class).single()).isEqualTo("GA-000001");
		assertThat(jdbc.sql("SELECT 'LP-' || lpad(nextval('lab_payment_number_seq')::text, 6, '0')").query(String.class).single()).isEqualTo("LP-000001");
		assertThat(jdbc.sql("SELECT permission_code FROM app_role_permission WHERE permission_code LIKE 'finance:expense:%' OR permission_code LIKE 'finance:lab:%' ORDER BY 1")
				.query(String.class).list()).as("seven permissions, ADMIN and DENTIST only").hasSize(14);
		assertThat(count("SELECT count(*) FROM app_role_permission WHERE role_code = 'ASSISTANT' AND (permission_code LIKE 'finance:expense:%' OR permission_code LIKE 'finance:lab:%')")).isZero();
		assertThat(count("SELECT count(*) FROM app_permission WHERE code LIKE 'finance:expense:%' OR code LIKE 'finance:lab:%'")).isEqualTo(7);
		// the payment already in the ledger still satisfies the extended check, which now also admits the void origins
		assertThat(count("SELECT count(*) FROM cash_movement WHERE origin_type = 'PAYMENT'")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'cash_movement_origin_type_check' AND conrelid = 'cash_movement'::regclass")
				.query(String.class).single()).contains("EXPENSE_VOID").contains("LAB_PAYMENT_VOID").contains("PAYMENT_REVERSAL");
	}

	@Test
	void theDocumentedManualRollbacksLeaveTheSchemaAsV23AndBothMigrationsCanBeAppliedAgain() throws Exception {
		seedHistory();
		List<String> before = fingerprints();
		migrate("25");
		List<String> v25 = rollbackStatements("V25__laboratories.sql");
		List<String> v24 = rollbackStatements("V24__expenses.sql");
		assertThat(v25).hasSizeGreaterThan(15);
		assertThat(v24).hasSizeGreaterThan(8);

		run(v25);
		for (String relation : V25) {
			assertThat(exists(relation)).as(relation).isFalse();
		}
		assertThat(exists("lab_payment_number_seq")).isFalse();
		assertThat(appliedVersion()).isEqualTo("24");
		assertThat(exists("expense")).as("V24 is untouched by the V25 rollback").isTrue();
		assertThat(count("SELECT count(*) FROM app_permission WHERE code LIKE 'finance:lab:%'")).isZero();

		run(v24);
		for (String relation : V24) {
			assertThat(exists(relation)).as(relation).isFalse();
		}
		assertThat(exists("expense_number_seq")).isFalse();
		assertThat(appliedVersion()).isEqualTo("23");
		assertThat(jdbc.sql("SELECT count(*) FROM pg_proc WHERE proname IN ('expense_guard', 'expense_attachment_guard', 'expense_void_cash_required', 'lab_order_guard', 'lab_cost_guard', 'lab_payment_guard', 'lab_payment_allocation_guard', 'lab_payment_void_cash_required') AND pronamespace = current_schema()::regnamespace")
				.query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'cash_movement_origin_type_check' AND conrelid = 'cash_movement'::regclass")
				.query(String.class).single()).doesNotContain("EXPENSE_VOID").doesNotContain("LAB_PAYMENT_VOID");
		assertThat(fingerprints()).isEqualTo(before);

		migrate("25");
		assertThat(appliedVersion()).isEqualTo("25");
		assertThat(exists("expense")).isTrue();
		assertThat(exists("lab_payment")).isTrue();
		assertThat(fingerprints()).isEqualTo(before);
	}
}
