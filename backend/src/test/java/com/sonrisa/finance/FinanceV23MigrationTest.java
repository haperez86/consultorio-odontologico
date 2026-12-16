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
 * Upgrade from V22 to V23 on a schema that already holds an order with items: nothing historical is touched or invented, the payment
 * structures start empty (no payment method is seeded, P-25) and the documented manual rollback leaves the schema at V22 so that V23
 * can be applied again. (A clean installation from V1 is what every other integration test does.) Synthetic data only.
 */
@TestPropertySource(properties = { "spring.flyway.target=22", "sonrisa.test.real-professionals=true" })
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class FinanceV23MigrationTest extends AbstractIntegrationTest {

	private static final List<String> HISTORICAL = List.of("patient", "clinical_record", "app_user", "app_role", "service", "work_order",
			"work_order_item", "work_order_adjustment", "work_order_event", "service_price", "service_category");

	@Autowired
	private Flyway flyway;
	@Autowired
	private DataSource dataSource;

	private void migrate() {
		Flyway.configure().configuration(flyway.getConfiguration()).target(MigrationVersion.fromVersion("23")).load().migrate();
	}

	private String appliedVersion() {
		return jdbc.sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1").query(String.class).single();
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
		result.add("permissions=" + md5("SELECT * FROM app_permission"));
		result.add("grants=" + md5("SELECT * FROM app_role_permission"));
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
	}

	@Test
	void upgradingFromV22LeavesEveryHistoricalRowIdenticalAndThePaymentStructuresEmptyAndUnseeded() {
		seedHistory();
		assertThat(appliedVersion()).isEqualTo("22");
		assertThat(exists("payment")).isFalse();
		List<String> before = fingerprints();

		migrate();

		assertThat(appliedVersion()).isEqualTo("23");
		assertThat(fingerprints()).as("orders, catalog and permissions are untouched (permissions finance:* were seeded by V21)").isEqualTo(before);
		for (String relation : List.of("payment_method", "payment", "payment_allocation", "payment_allocation_release", "payment_reversal", "refund",
				"cash_movement", "payment_allocation_active_v", "payment_balance_v")) {
			assertThat(exists(relation)).as(relation).isTrue();
			assertThat(jdbc.sql("SELECT count(*) FROM " + relation).query(Long.class).single()).as("no backfill or seed of " + relation).isZero();
		}
		// the derived balance of the pre-existing order is its agreed value: nothing was paid
		assertThat(jdbc.sql("SELECT count(*) FROM work_order_balance_v WHERE agreed_amount = 300 AND applied_amount = 0 AND outstanding_amount = 300")
				.query(Long.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM patient_balance_v WHERE outstanding = 300 AND received = 0 AND credit = 0").query(Long.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT 'RC-' || lpad(nextval('payment_receipt_seq')::text, 6, '0')").query(String.class).single()).isEqualTo("RC-000001");
		assertThat(jdbc.sql("SELECT count(*) FROM app_permission WHERE code LIKE 'finance:%'").query(Long.class).single()).as("V23 seeds no permission").isEqualTo(8);
	}

	@Test
	void theDocumentedManualRollbackLeavesTheSchemaAsV22AndV23CanBeAppliedAgain() throws Exception {
		seedHistory();
		List<String> before = fingerprints();
		migrate();
		List<String> statements = new ArrayList<>();
		boolean inBlock = false;
		for (String line : Files.readAllLines(Path.of("src/main/resources/db/migration/V23__payments.sql"))) {
			if (line.startsWith("-- ROLLBACK")) {
				inBlock = true;
				continue;
			}
			if (inBlock && line.startsWith("--   ")) {
				statements.add(line.substring(5));
			}
		}
		assertThat(statements).hasSizeGreaterThan(15);
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			for (String sql : statements) {
				statement.execute(sql);
			}
		}
		for (String relation : List.of("payment_method", "payment", "payment_allocation", "payment_allocation_release", "payment_reversal", "refund",
				"cash_movement", "payment_allocation_active_v", "payment_balance_v", "work_order_balance_v", "patient_balance_v", "payment_receipt_seq")) {
			assertThat(exists(relation)).as(relation).isFalse();
		}
		assertThat(jdbc.sql("SELECT count(*) FROM pg_proc WHERE proname IN ('payment_lock', 'payment_guard', 'payment_allocation_guard', 'refund_guard', 'cash_movement_required') AND pronamespace = current_schema()::regnamespace")
				.query(Long.class).single()).isZero();
		assertThat(appliedVersion()).isEqualTo("22");
		assertThat(fingerprints()).isEqualTo(before);
		migrate();
		assertThat(appliedVersion()).isEqualTo("23");
		assertThat(exists("payment")).isTrue();
		assertThat(fingerprints()).isEqualTo(before);
	}
}
