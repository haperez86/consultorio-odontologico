package com.sonrisa.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.core.env.Environment;

import com.sonrisa.support.AbstractIntegrationTest;

/**
 * With the roles separated (sonrisa_migrator owns the schema, sonrisa_app only runs the application) the runtime
 * account must not be able to weaken the audit trail. Skipped while a single account does everything.
 */
class AuditImmutabilityIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private Environment env;

	@BeforeEach
	void onlyWhenRolesAreSeparated() {
		String owner = env.getProperty("spring.flyway.user");
		String runtime = env.getProperty("spring.datasource.username");
		assumeTrue(owner != null && !owner.equals(runtime),
				"Roles are not separated: set SONRISA_DB_MIGRATOR_USER/PASSWORD to run this test");
	}

	private void assertDenied(String sql) {
		assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql).isInstanceOf(DataAccessException.class);
	}

	@Test
	void runtimeAccountCannotDisableDropOrRewriteTheAuditTrail() {
		List<String> forbidden = List.of(
				"ALTER TABLE audit_event DISABLE TRIGGER audit_event_no_update_delete",
				"ALTER TABLE audit_event DISABLE TRIGGER ALL",
				"DROP TRIGGER audit_event_no_update_delete ON audit_event",
				"DROP FUNCTION audit_event_reject_change() CASCADE",
				"DROP TABLE audit_event",
				"ALTER TABLE audit_event OWNER TO " + env.getProperty("spring.datasource.username"),
				"TRUNCATE audit_event",
				"UPDATE audit_event SET outcome = 'SUCCESS'",
				"DELETE FROM audit_event",
				"SET session_replication_role = replica",
				"CREATE TABLE intruder (id int)");
		forbidden.forEach(this::assertDenied);
	}

	@Test
	void runtimeAccountIsNotMemberOfTheOwnerRoleAndOwnsNothingProtected() {
		String owner = env.getProperty("spring.flyway.user");
		assertThatThrownBy(() -> jdbc.sql("SET ROLE " + owner).update()).isInstanceOf(DataAccessException.class);
		assertThat(jdbc.sql("SELECT pg_has_role(current_user, :o, 'MEMBER')").param("o", owner)
				.query(Boolean.class).single()).isFalse();
		assertThat(jdbc.sql("SELECT pg_get_userbyid(relowner) FROM pg_class WHERE relname = 'audit_event' "
				+ "AND relnamespace = current_schema()::regnamespace").query(String.class).single())
				.isEqualTo(owner);
		assertThat(jdbc.sql("""
				SELECT rolsuper OR rolcreaterole OR rolcreatedb OR rolbypassrls OR rolreplication
				FROM pg_roles WHERE rolname = current_user""").query(Boolean.class).single()).isFalse();
	}

	@Test
	void auditStillWorksAndTheRuntimeAccountHoldsOnlySelectAndInsert() {
		for (String privilege : List.of("UPDATE", "DELETE", "TRUNCATE", "TRIGGER", "REFERENCES")) {
			assertThat(jdbc.sql("SELECT has_table_privilege(current_user, 'audit_event', :p)")
					.param("p", privilege).query(Boolean.class).single()).as(privilege).isFalse();
		}
		long before = jdbc.sql("SELECT count(*) FROM audit_event").query(Long.class).single();
		jdbc.sql("INSERT INTO audit_event (event_type, outcome) VALUES ('ROLE_VERIFICATION', 'SUCCESS')").update();
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event").query(Long.class).single()).isEqualTo(before + 1);
	}
}
