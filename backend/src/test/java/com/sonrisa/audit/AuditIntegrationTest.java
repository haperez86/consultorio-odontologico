package com.sonrisa.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.test.web.servlet.MvcResult;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

class AuditIntegrationTest extends AbstractIntegrationTest {

	private void insertEvent() {
		jdbc.sql("INSERT INTO audit_event (event_type, outcome) VALUES ('LOGIN_SUCCESS', 'SUCCESS')").update();
	}

	@Test
	void databaseRejectsUpdateDeleteAndTruncate() {
		insertEvent();

		assertThatThrownBy(() -> jdbc.sql("UPDATE audit_event SET outcome = 'FAILURE'").update())
				.isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM audit_event").update())
				.isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.sql("TRUNCATE audit_event").update())
				.isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event").query(Long.class).single()).isPositive();
	}

	@Test
	void loginAttemptsAreAuditedWithoutPasswords() throws Exception {
		String email = createUser("ASSISTANT");
		client().login(email, "Wrong-Passw0rd-123");
		client().login(email, PASSWORD);

		List<String> rows = jdbc.sql("""
				SELECT event_type || ' ' || outcome || ' ' || coalesce(CAST(details AS text), '')
				FROM audit_event WHERE actor_email = :e
				""").param("e", email).query(String.class).list();
		assertThat(rows).anyMatch(r -> r.startsWith("LOGIN_FAILURE FAILURE"))
				.anyMatch(r -> r.startsWith("LOGIN_SUCCESS SUCCESS"));
		assertThat(String.join("\n", rows)).doesNotContain(PASSWORD).doesNotContain("Wrong-Passw0rd-123");
		long leaks = jdbc.sql("SELECT count(*) FROM audit_event WHERE CAST(details AS text) LIKE :a "
				+ "OR CAST(details AS text) LIKE :b")
				.param("a", "%" + PASSWORD + "%").param("b", "%Wrong-Passw0rd-123%")
				.query(Long.class).single();
		assertThat(leaks).isZero();
	}

	@Test
	void unknownAccountFailuresDoNotStoreNonEmailInput() throws Exception {
		client().login("looks-like-a-password-123", "whatever-123");

		long stored = jdbc.sql("SELECT count(*) FROM audit_event WHERE actor_email = 'looks-like-a-password-123'")
				.query(Long.class).single();
		assertThat(stored).isZero();
	}

	@Test
	void auditEventsEndpointIsPagedAndFilterable() throws Exception {
		String email = createUser("ADMIN");
		ApiClient admin = loggedIn(email);

		MvcResult result = admin.get("/api/admin/audit-events?eventType=login_success&actor=" + email + "&size=5")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].eventType").value("LOGIN_SUCCESS"))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.size").value(5))
				.andReturn();
		assertThat(result.getResponse().getContentAsString()).doesNotContain(PASSWORD).doesNotContain("$2a$");

		admin.get("/api/admin/audit-events?eventType=NOT_A_TYPE").andExpect(status().isBadRequest());
	}

	@Test
	void seededRolesAndPermissionsMatchTheSpecification() {
		List<String> adminPermissions = jdbc.sql("""
				SELECT permission_code FROM app_role_permission WHERE role_code = 'ADMIN' ORDER BY permission_code
				""").query(String.class).list();
		assertThat(adminPermissions).containsExactly("audit:read", "clinic:read", "clinic:update", "file:read",
				"file:write", "role:read", "user:manage", "user:read");
		for (String role : List.of("DENTIST", "ASSISTANT")) {
			assertThat(jdbc.sql("SELECT permission_code FROM app_role_permission WHERE role_code = :r")
					.param("r", role).query(String.class).list()).containsExactly("clinic:read");
		}
		assertThat(jdbc.sql("SELECT code FROM app_role ORDER BY code").query(String.class).list())
				.containsExactly("ADMIN", "ASSISTANT", "DENTIST");
	}

	@Test
	void sessionTablesAndIdentityTablesExistButNoClinicalTables() {
		List<String> tables = jdbc.sql("""
				SELECT table_name FROM information_schema.tables
				WHERE table_schema = current_schema() AND table_name <> 'flyway_schema_history'
				""").query(String.class).list();
		assertThat(tables).contains("spring_session", "spring_session_attributes", "app_user", "app_role",
				"app_permission", "app_role_permission", "app_user_role", "audit_event", "clinic", "clinic_professional",
				"stored_file");
	}
}
