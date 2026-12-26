package com.sonrisa.documents;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import com.sonrisa.support.AbstractIntegrationTest;

/**
 * V17 (clinical record number) against a real PostgreSQL: upgrade from V16 with existing records, every database rule,
 * least-privilege permissions of the application role, atomicity of the audit event, concurrency and rollback.
 * Synthetic data only; each test migrates its own disposable schema from V16.
 */
@TestPropertySource(properties = { "spring.flyway.target=16", "sonrisa.test.real-professionals=true" })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ClinicalRecordNumberV17MigrationTest extends AbstractIntegrationTest {

	@Autowired
	private Flyway flyway;
	@Autowired
	private DataSource dataSource;

	private UUID actor;

	private void migrate(Map<String, String> placeholders) {
		Flyway.configure().configuration(flyway.getConfiguration()).placeholders(placeholders).target(MigrationVersion.fromVersion("17")).load()
				.migrate();
	}

	private void migrate() {
		migrate(new HashMap<>(flyway.getConfiguration().getPlaceholders()));
	}

	private String appliedVersion() {
		return jdbc.sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1")
				.query(String.class).single();
	}

	private UUID patient() {
		if (actor == null) {
			actor = users.findByEmail(createUser("DENTIST")).orElseThrow().id();
		}
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO patient (id, document_type, document_number, document_number_norm, first_name, last_name, name_key,
				                     search_text, birth_date, phone, created_by)
				VALUES (:id, 'CC', :n, :n, 'Paciente', 'Sintetico', 'paciente|sintetico', 'paciente sintetico', DATE '1990-01-01', '3000000000', :u)""")
				.param("id", id).param("n", "H" + id.toString().substring(0, 8)).param("u", actor).update();
		return id;
	}

	private UUID record(UUID patient) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO clinical_record (id, patient_id, opened_by) VALUES (:id, :p, :u)").param("id", id).param("p", patient)
				.param("u", actor).update();
		return id;
	}

	private UUID newRecord() {
		return record(patient());
	}

	private void assign(UUID record, String number, String source) {
		assertThat(jdbc.sql("""
				UPDATE clinical_record SET record_number = :n, record_number_source = :s, record_number_set_at = now(),
				       record_number_set_by = :u WHERE id = :id AND record_number IS NULL""")
				.param("n", number).param("s", source).param("u", actor).param("id", record).update()).isEqualTo(1);
	}

	private String numberOf(UUID record) {
		return jdbc.sql("SELECT record_number FROM clinical_record WHERE id = :id").param("id", record).query(String.class).optional()
				.orElse(null);
	}

	private String fingerprintOfRecords() {
		return jdbc.sql("SELECT coalesce(md5(string_agg(id || '|' || patient_id || '|' || opened_at || '|' || opened_by, ';' ORDER BY id)), '') FROM clinical_record")
				.query(String.class).single();
	}

	// --- upgrade from V16 and clean install ---

	@Test
	void upgradingFromV16LeavesExistingRecordsWithoutNumberAndUntouched() {
		UUID p1 = patient();
		UUID r1 = record(p1);
		UUID r2 = newRecord();
		String before = fingerprintOfRecords();
		String patientsBefore = jdbc.sql("SELECT md5(string_agg(t::text, ';' ORDER BY id)) FROM patient t").query(String.class).single();
		assertThat(appliedVersion()).isEqualTo("16");

		migrate();

		assertThat(appliedVersion()).isEqualTo("17");
		assertThat(fingerprintOfRecords()).as("existing records unchanged").isEqualTo(before);
		assertThat(jdbc.sql("SELECT md5(string_agg(t::text, ';' ORDER BY id)) FROM patient t").query(String.class).single())
				.isEqualTo(patientsBefore);
		assertThat(jdbc.sql("""
				SELECT count(*) FROM clinical_record WHERE record_number IS NULL AND record_number_source IS NULL
				   AND record_number_set_at IS NULL AND record_number_set_by IS NULL""").query(Long.class).single()).isEqualTo(2);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'CLINICAL_RECORD_NUMBER_ASSIGNED'")
				.query(Long.class).single()).as("no retroactive numbering or audit").isZero();
		assertThatThrownBy(() -> record(p1)).as("still one record per patient").hasMessageContaining("clinical_record");
		assertThat(r1).isNotEqualTo(r2);
	}

	@Test
	void cleanInstallCreatesEveryObject() {
		migrate();
		assertThat(jdbc.sql("""
				SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = 'clinical_record'
				   AND column_name IN ('record_number','record_number_source','record_number_set_at','record_number_set_by')""")
				.query(Long.class).single()).isEqualTo(4);
		for (String relation : List.of("clinical_record_number_seq", "clinical_record_number_uidx")) {
			assertThat(jdbc.sql("SELECT to_regclass(:r) IS NOT NULL").param("r", relation).query(Boolean.class).single()).as(relation).isTrue();
		}
		assertThat(jdbc.sql("""
				SELECT string_agg(tgname::text, ',' ORDER BY tgname) FROM pg_trigger WHERE tgrelid = 'clinical_record'::regclass AND NOT tgisinternal""")
				.query(String.class).single()).contains("clinical_record_number_guard_trg", "clinical_record_number_audit_trg",
						"clinical_record_no_truncate_trg");
		assertThat(jdbc.sql("SELECT next_clinical_record_number()").query(String.class).single()).isEqualTo("HC-000001");
	}

	// --- database rules ---

	@Test
	void assignmentRulesAreEnforcedByTheDatabase() {
		migrate();
		UUID a = newRecord();
		UUID b = newRecord();
		UUID c = newRecord();

		assign(a, "H-4521", "PHYSICAL");
		assertThat(numberOf(a)).isEqualTo("H-4521");
		assertThat(jdbc.sql("SELECT record_number_set_by FROM clinical_record WHERE id = :id").param("id", a).query(UUID.class).single())
				.isEqualTo(actor);

		// automatic numbering: HC-000001 then HC-000002
		assign(b, jdbc.sql("SELECT next_clinical_record_number()").query(String.class).single(), "SEQUENCE");
		assign(c, jdbc.sql("SELECT next_clinical_record_number()").query(String.class).single(), "SEQUENCE");
		assertThat(numberOf(b)).isEqualTo("HC-000001");
		assertThat(numberOf(c)).isEqualTo("HC-000002");

		UUID d = newRecord();
		// duplicate, case-insensitively
		assertThatThrownBy(() -> assign(d, "h-4521", "PHYSICAL")).hasMessageContaining("clinical_record_number_uidx");
		// spaces, edge spaces and the reserved sequence namespace are rejected for physical numbers
		for (String bad : List.of("H 4521", " H-1", "H-1 ", "HC-000009", "hc-9", "", "-1", "H".repeat(31), "Ñandú-1")) {
			assertThatThrownBy(() -> assign(d, bad, "PHYSICAL")).as("physical '" + bad + "'")
					.satisfiesAnyOf(ex -> assertThat(ex.getMessage()).contains("clinical_record_number_chk"),
							ex -> assertThat(ex.getMessage()).contains("demasiado largo"));
		}
		// a sequence number must have the generated format; a half-filled assignment is rejected
		assertThatThrownBy(() -> assign(d, "X-1", "SEQUENCE")).hasMessageContaining("clinical_record_number_chk");
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinical_record SET record_number = 'OK-1' WHERE id = :id").param("id", d).update())
				.hasMessageContaining("clinical_record_number_chk");
		assertThat(numberOf(d)).isNull();

		// a second assignment, any change, clearing it, deleting it or truncating the table are all refused
		assertThat(jdbc.sql("""
				UPDATE clinical_record SET record_number = 'Z-9', record_number_source = 'PHYSICAL', record_number_set_at = now(),
				       record_number_set_by = :u WHERE id = :id AND record_number IS NULL""").param("u", actor).param("id", a).update())
				.as("compare-and-set affects no row").isZero();
		for (String sql : List.of(
				"UPDATE clinical_record SET record_number = 'Z-9' WHERE id = '%s'",
				"UPDATE clinical_record SET record_number = record_number WHERE id = '%s'",
				"UPDATE clinical_record SET record_number = NULL, record_number_source = NULL, record_number_set_at = NULL, record_number_set_by = NULL WHERE id = '%s'",
				"UPDATE clinical_record SET record_number_source = 'SEQUENCE' WHERE id = '%s'",
				"UPDATE clinical_record SET opened_at = now() - interval '1 day' WHERE id = '%s'",
				"UPDATE clinical_record SET patient_id = '" + UUID.randomUUID() + "' WHERE id = '%s'",
				"DELETE FROM clinical_record WHERE id = '%s'")) {
			assertThatThrownBy(() -> jdbc.sql(sql.formatted(a)).update()).as(sql).isNotNull();
		}
		// an unnumbered record cannot be touched either, except to assign its number
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinical_record SET opened_at = now() - interval '1 day' WHERE id = :id").param("id", d).update())
				.hasMessageContaining("only the record number can be assigned");
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinical_record SET opened_by = :u WHERE id = :id").param("u", actor).param("id", d).update())
				.hasMessageContaining("must assign its number");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM clinical_record WHERE id = :id").param("id", d).update())
				.hasMessageContaining("cannot be deleted");
		assertThatThrownBy(() -> jdbc.sql("TRUNCATE clinical_record CASCADE").update()).hasMessageContaining("cannot be truncated");
		assertThat(numberOf(a)).isEqualTo("H-4521");
	}

	@Test
	void everyAssignmentWritesItsAuditEventInTheSameTransaction() {
		migrate();
		UUID a = newRecord();
		UUID b = newRecord();
		assign(a, "H-1", "PHYSICAL");
		Map<String, Object> event = jdbc.sql("""
				SELECT event_type, outcome, actor_user_id, details->>'recordNumber' AS num, details->>'source' AS src,
				       details->>'recordId' AS rid FROM audit_event WHERE event_type = 'CLINICAL_RECORD_NUMBER_ASSIGNED'""").query().singleRow();
		assertThat(event).containsEntry("outcome", "SUCCESS").containsEntry("num", "H-1").containsEntry("src", "PHYSICAL")
				.containsEntry("rid", a.toString());
		assertThat(event.get("actor_user_id")).isEqualTo(actor);

		// Rolled-back transaction: neither the number nor its event survive.
		try (Connection connection = dataSource.getConnection()) {
			connection.setAutoCommit(false);
			try (PreparedStatement statement = connection.prepareStatement("""
					UPDATE clinical_record SET record_number = 'H-2', record_number_source = 'PHYSICAL', record_number_set_at = now(),
					       record_number_set_by = ? WHERE id = ?""")) {
				statement.setObject(1, actor);
				statement.setObject(2, b);
				assertThat(statement.executeUpdate()).isEqualTo(1);
			}
			connection.rollback();
		}
		catch (SQLException ex) {
			throw new IllegalStateException(ex);
		}
		assertThat(numberOf(b)).isNull();
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'CLINICAL_RECORD_NUMBER_ASSIGNED'").query(Long.class)
				.single()).isEqualTo(1);
		// A record created already numbered is audited too.
		UUID p = patient();
		jdbc.sql("""
				INSERT INTO clinical_record (id, patient_id, opened_by, record_number, record_number_source, record_number_set_at, record_number_set_by)
				VALUES (:id, :p, :u, 'HC-000042', 'SEQUENCE', now(), :u)""").param("id", UUID.randomUUID()).param("p", p).param("u", actor).update();
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'CLINICAL_RECORD_NUMBER_ASSIGNED' AND details->>'operation' = 'insert'")
				.query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void twoSimultaneousAssignmentsNeverProduceDuplicatesOrTwoNumbers() throws Exception {
		migrate();
		UUID shared = newRecord();
		List<UUID> many = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			many.add(newRecord());
		}
		ExecutorService pool = Executors.newFixedThreadPool(6);
		try {
			// same record, two writers racing for the single permitted assignment
			CountDownLatch go = new CountDownLatch(1);
			List<Future<Integer>> racers = new ArrayList<>();
			for (String number : List.of("RACE-A", "RACE-B")) {
				racers.add(pool.submit(() -> {
					go.await();
					return jdbc.sql("""
							UPDATE clinical_record SET record_number = :n, record_number_source = 'PHYSICAL', record_number_set_at = now(),
							       record_number_set_by = :u WHERE id = :id AND record_number IS NULL""")
							.param("n", number).param("u", actor).param("id", shared).update();
				}));
			}
			go.countDown();
			int winners = 0;
			for (Future<Integer> racer : racers) {
				winners += racer.get();
			}
			assertThat(winners).as("exactly one assignment wins").isEqualTo(1);
			assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE details->>'recordId' = :r").param("r", shared.toString())
					.query(Long.class).single()).isEqualTo(1);

			// six records taking automatic numbers concurrently: all distinct
			CountDownLatch start = new CountDownLatch(1);
			List<Future<String>> numbers = new ArrayList<>();
			for (UUID record : many) {
				Callable<String> job = () -> {
					start.await();
					String number = jdbc.sql("SELECT next_clinical_record_number()").query(String.class).single();
					assign(record, number, "SEQUENCE");
					return number;
				};
				numbers.add(pool.submit(job));
			}
			start.countDown();
			List<String> assigned = new ArrayList<>();
			for (Future<String> number : numbers) {
				assigned.add(number.get());
			}
			assertThat(assigned).doesNotHaveDuplicates().hasSize(6).allMatch(n -> n.matches("HC-\\d{6}"));
		}
		finally {
			pool.shutdownNow();
		}
	}

	// --- permissions of the application role and atomic audit ---

	private String probeRole() {
		// Creating a role needs CREATEROLE, which a developer database user may not have: skip instead of failing.
		assumeTrue(jdbc.sql("SELECT rolsuper OR rolcreaterole FROM pg_roles WHERE rolname = current_user")
				.query(Boolean.class).single(), "The database user cannot create roles");
		String role = "v17_probe_" + UUID.randomUUID().toString().substring(0, 8);
		String schema = jdbc.sql("SELECT current_schema()").query(String.class).single();
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			statement.execute("CREATE ROLE " + role + " NOLOGIN");
			statement.execute("GRANT USAGE ON SCHEMA " + schema + " TO " + role);
			// Same grants the application role has before V17 (V3, V7, V12).
			statement.execute("GRANT SELECT, INSERT ON clinical_record TO " + role);
			statement.execute("GRANT SELECT ON app_user, patient TO " + role);
			statement.execute("GRANT SELECT, INSERT ON audit_event TO " + role);
		}
		catch (SQLException ex) {
			throw new IllegalStateException(ex);
		}
		return role;
	}

	private void dropRole(String role) {
		String schema = jdbc.sql("SELECT current_schema()").query(String.class).single();
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			statement.execute("DROP OWNED BY " + role);
			statement.execute("DROP ROLE " + role);
			assertThat(schema).isNotBlank();
		}
		catch (SQLException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** Runs one statement as the probe role (SET ROLE) and returns the failure message, or "OK:<rows>". */
	private String asRole(String role, String sql, Object... params) {
		try (Connection connection = dataSource.getConnection()) {
			try (Statement statement = connection.createStatement()) {
				statement.execute("SET ROLE " + role);
			}
			try (PreparedStatement statement = connection.prepareStatement(sql)) {
				for (int i = 0; i < params.length; i++) {
					statement.setObject(i + 1, params[i]);
				}
				return "OK:" + (statement.execute() ? "rows" : statement.getUpdateCount());
			}
			finally {
				try (Statement reset = connection.createStatement()) {
					reset.execute("RESET ROLE");
				}
			}
		}
		catch (SQLException ex) {
			return ex.getMessage();
		}
	}

	private static final String ASSIGN = """
			UPDATE clinical_record SET record_number = ?, record_number_source = 'PHYSICAL', record_number_set_at = now(),
			       record_number_set_by = ? WHERE id = ? AND record_number IS NULL""";

	@Test
	void theApplicationRoleCanOnlyAssignTheNumberAndNothingElse() {
		String role = probeRole();
		try {
			Map<String, String> placeholders = new HashMap<>(flyway.getConfiguration().getPlaceholders());
			placeholders.put("app_role", role);
			migrate(placeholders);
			UUID record = newRecord();
			UUID other = newRecord();

			assertThat(asRole(role, "SELECT next_clinical_record_number()")).startsWith("OK");
			assertThat(asRole(role, ASSIGN, "H-77", actor, record)).isEqualTo("OK:1");
			assertThat(numberOf(record)).isEqualTo("H-77");
			assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'CLINICAL_RECORD_NUMBER_ASSIGNED'")
					.query(Long.class).single()).isEqualTo(1);
			// outside the four number columns: no privilege
			assertThat(asRole(role, "UPDATE clinical_record SET opened_by = ? WHERE id = ?", actor, other)).contains("permiso denegado");
			assertThat(asRole(role, "UPDATE clinical_record SET opened_at = now() WHERE id = ?", other)).contains("permiso denegado");
			assertThat(asRole(role, "DELETE FROM clinical_record WHERE id = ?", other)).contains("permiso denegado");
			assertThat(asRole(role, "TRUNCATE clinical_record")).contains("permiso denegado");
			// and the audit trail stays append-only for it
			assertThat(asRole(role, "DELETE FROM audit_event")).contains("permiso denegado");
			assertThat(asRole(role, "UPDATE audit_event SET outcome = 'FAILURE'")).contains("permiso denegado");
			// a second assignment through the allowed columns is still refused by the trigger
			assertThat(asRole(role, "UPDATE clinical_record SET record_number = 'H-78' WHERE id = ?", record)).contains("permanent");
			assertThat(numberOf(record)).isEqualTo("H-77");
			assertThat(jdbc.sql("SELECT has_sequence_privilege(:r, 'clinical_record_number_seq', 'USAGE')").param("r", role)
					.query(Boolean.class).single()).isTrue();
		}
		finally {
			dropRole(role);
		}
	}

	@Test
	void ifTheAuditEventCannotBeWrittenTheAssignmentDoesNotHappen() {
		String role = probeRole();
		try {
			Map<String, String> placeholders = new HashMap<>(flyway.getConfiguration().getPlaceholders());
			placeholders.put("app_role", role);
			migrate(placeholders);
			UUID record = newRecord();
			try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
				statement.execute("REVOKE INSERT ON audit_event FROM " + role);
			}
			catch (SQLException ex) {
				throw new IllegalStateException(ex);
			}
			assertThat(asRole(role, ASSIGN, "H-90", actor, record)).contains("permiso denegado");
			assertThat(numberOf(record)).as("no assignment without its event").isNull();
			assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'CLINICAL_RECORD_NUMBER_ASSIGNED'")
					.query(Long.class).single()).isZero();
		}
		finally {
			dropRole(role);
		}
	}

	// --- failure and rollback ---

	@Test
	void aFailingV17MigrationLeavesNothingBehind() {
		jdbc.sql("CREATE SEQUENCE clinical_record_number_seq").update(); // collides with V17's own sequence
		UUID record = newRecord();
		String before = fingerprintOfRecords();
		assertThatThrownBy(this::migrate).isInstanceOf(FlywayException.class);
		assertThat(appliedVersion()).isEqualTo("16");
		assertThat(jdbc.sql("""
				SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = 'clinical_record'
				   AND column_name = 'record_number'""").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT to_regprocedure('next_clinical_record_number()') IS NULL").query(Boolean.class).single()).isTrue();
		assertThat(fingerprintOfRecords()).isEqualTo(before);
		assertThat(record).isNotNull();
	}

	@Test
	void theDocumentedManualRollbackWorksBeforeAnyNumberIsAssigned() throws Exception {
		migrate();
		UUID record = newRecord();
		List<String> statements = new ArrayList<>();
		boolean inBlock = false;
		for (String line : Files.readAllLines(Path.of("src/main/resources/db/migration/V17__clinical_record_number.sql"))) {
			if (line.startsWith("-- ROLLBACK")) {
				inBlock = true;
				continue;
			}
			if (inBlock && line.startsWith("--   ")) {
				statements.add(line.substring(5));
			}
		}
		assertThat(statements).isNotEmpty();
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			for (String sql : statements) {
				statement.execute(sql);
			}
		}
		assertThat(jdbc.sql("""
				SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = 'clinical_record'
				   AND column_name LIKE 'record_number%'""").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM pg_trigger WHERE tgrelid = 'clinical_record'::regclass AND tgname LIKE 'clinical_record_%' AND NOT tgisinternal")
				.query(Long.class).single()).isZero();
		assertThat(appliedVersion()).isEqualTo("16");
		assertThat(record).isNotNull();
	}
}
