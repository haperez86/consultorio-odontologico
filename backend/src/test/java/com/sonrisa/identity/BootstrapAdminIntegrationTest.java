package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

import com.sonrisa.identity.application.BootstrapAdminService;
import com.sonrisa.support.AbstractIntegrationTest;

/** Own context (and schema), so the user table starts empty. */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
		"sonrisa.bootstrap.admin-email=Initial.Admin@Example.Test",
		"sonrisa.bootstrap.admin-password=Bootstrap-Synthetic-9x" })
class BootstrapAdminIntegrationTest extends AbstractIntegrationTest {

	private static final String BOOTSTRAP_PASSWORD = "Bootstrap-Synthetic-9x";

	@Autowired
	private BootstrapAdminService bootstrapService;

	@Test
	void initialAdministratorIsCreatedOnceAndCanLogIn(CapturedOutput output) throws Exception {
		assertThat(users.count()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT role_code FROM app_user_role").query(String.class).list())
				.containsExactly("ADMIN");

		client().login("initial.admin@example.test", BOOTSTRAP_PASSWORD)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.roles[0]").value("ADMIN"))
				.andExpect(jsonPath("$.mustChangePassword").value(true));

		// Running the bootstrap again must not create another user.
		assertThat(bootstrapService.bootstrapIfNeeded()).isFalse();
		assertThat(users.count()).isEqualTo(1);

		assertThat(output.getAll()).doesNotContain(BOOTSTRAP_PASSWORD);
		long leaks = jdbc.sql("SELECT count(*) FROM audit_event WHERE CAST(details AS text) LIKE :p "
				+ "OR coalesce(actor_email, '') LIKE :p").param("p", "%" + BOOTSTRAP_PASSWORD + "%")
				.query(Long.class).single();
		assertThat(leaks).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'ADMIN_BOOTSTRAPPED'")
				.query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void passwordIsStoredOnlyAsBcryptHash() {
		String hash = jdbc.sql("SELECT password_hash FROM app_user").query(String.class).single();
		assertThat(hash).startsWith("$2").isNotEqualTo(BOOTSTRAP_PASSWORD);
	}
}
