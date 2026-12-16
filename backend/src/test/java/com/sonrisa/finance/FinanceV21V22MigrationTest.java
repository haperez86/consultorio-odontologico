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
 * Upgrade from V20 to V22 on a schema that already holds clinical data and catalog prices: nothing historical is touched or invented,
 * the new structures start empty, the 6 services are extended (not replaced) and the documented manual rollback leaves the schema at
 * V20. (A clean installation from V1 is what every other integration test does.) Synthetic data only.
 */
@TestPropertySource(properties = { "spring.flyway.target=20", "sonrisa.test.real-professionals=true" })
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class FinanceV21V22MigrationTest extends AbstractIntegrationTest {

	/** Rows of these tables must be byte-identical after V21 and V22 (service is compared on its pre-V21 columns). */
	private static final List<String> HISTORICAL = List.of("patient", "clinical_record", "treatment_plan", "treatment_item", "app_user",
			"app_role", "patient_document", "document_template");

	@Autowired
	private Flyway flyway;
	@Autowired
	private DataSource dataSource;

	private void migrate() {
		Flyway.configure().configuration(flyway.getConfiguration()).target(MigrationVersion.fromVersion("22")).load().migrate();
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
		result.add("service=" + md5("SELECT id, name, name_key, description, category, suggested_duration_minutes, price_type, reference_price, active FROM service"));
		result.add("permissions=" + md5("SELECT * FROM app_permission WHERE code NOT LIKE 'finance:%'"));
		result.add("grants=" + md5("SELECT * FROM app_role_permission WHERE permission_code NOT LIKE 'finance:%'"));
		return result;
	}

	private void seedHistory() {
		UUID user = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		UUID patient = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name, name_key, search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01', '3000000000', :u)""")
				.param("id", patient).param("n", "M" + patient.toString().substring(0, 8)).param("u", user).update();
		UUID record = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", record).param("p", patient).param("u", user).update();
		jdbc.sql("UPDATE service SET price_type = 'FIXED', reference_price = 123456.00 WHERE name_key = 'resinas'").update();
	}

	@Test
	void upgradingFromV20LeavesEveryHistoricalRowIdenticalAndTheNewStructuresEmpty() {
		seedHistory();
		assertThat(appliedVersion()).isEqualTo("20");
		assertThat(exists("service_price")).isFalse();
		assertThat(exists("work_order")).isFalse();
		List<String> before = fingerprints();

		migrate();

		assertThat(appliedVersion()).isEqualTo("22");
		assertThat(fingerprints()).as("the clinical data, the 6 services and the previous permissions are untouched").isEqualTo(before);
		for (String relation : List.of("service_price", "service_category", "work_order", "work_order_item", "work_order_adjustment", "work_order_event",
				"work_order_value_v")) {
			assertThat(exists(relation)).as(relation).isTrue();
			assertThat(jdbc.sql("SELECT count(*) FROM " + relation).query(Long.class).single()).as("no backfill of " + relation).isZero();
		}
		// the catalog price of the old screen is NOT turned into a validated tariff: nothing is imported or invented
		assertThat(jdbc.sql("SELECT reference_price FROM service WHERE name_key = 'resinas'").query(java.math.BigDecimal.class).single()).isEqualByComparingTo("123456");
		assertThat(jdbc.sql("SELECT count(*) FROM service WHERE category_id IS NOT NULL OR parent_service_id IS NOT NULL").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM service").query(Long.class).single()).isEqualTo(6);
		assertThat(jdbc.sql("SELECT count(*) FROM app_permission WHERE code LIKE 'finance:%'").query(Long.class).single()).isEqualTo(8);
		// the first number of the consecutive is OT-000001
		assertThat(jdbc.sql("SELECT 'OT-' || lpad(nextval('work_order_number_seq')::text, 6, '0')").query(String.class).single()).isEqualTo("OT-000001");
	}

	@Test
	void theDocumentedManualRollbackLeavesTheSchemaAsV20AndBothMigrationsCanBeAppliedAgain() throws Exception {
		seedHistory();
		List<String> before = fingerprints();
		migrate();
		// V22 first, then V21: each file documents its own statements, one per line
		List<String> statements = new ArrayList<>();
		for (String file : List.of("V22__work_orders.sql", "V21__finance_tariffs_and_categories.sql")) {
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
		}
		assertThat(statements).hasSizeGreaterThan(15);
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			for (String sql : statements) {
				statement.execute(sql);
			}
		}
		for (String relation : List.of("service_price", "service_category", "work_order", "work_order_item", "work_order_adjustment",
				"work_order_event", "work_order_value_v", "work_order_number_seq")) {
			assertThat(exists(relation)).as(relation).isFalse();
		}
		assertThat(jdbc.sql("""
				SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = 'service'
				AND column_name IN ('category_id', 'parent_service_id')""").query(Long.class).single()).isZero();
		assertThat(appliedVersion()).isEqualTo("20");
		assertThat(fingerprints()).isEqualTo(before);
		migrate();
		assertThat(appliedVersion()).isEqualTo("22");
		assertThat(exists("work_order")).isTrue();
		assertThat(fingerprints()).isEqualTo(before);
	}
}
