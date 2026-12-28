package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

/** As shipped there is no delivery: the recovery is off and creates nothing. */
class PasswordResetDisabledTest extends AbstractIntegrationTest {

	@Test
	void isOffWithoutADeliveryChannel() throws Exception {
		String email = createUser("DENTIST");
		ApiClient anonymous = client().primeCsrf();
		anonymous.get("/api/auth/password-reset").andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
		anonymous.post("/api/auth/password-reset/request", "{\"email\":\"" + email + "\"}").andExpect(status().isAccepted());
		anonymous.post("/api/auth/password-reset/confirm", "{\"token\":\"x\",\"newPassword\":\"Another-Synthetic-9\"}")
				.andExpect(status().isBadRequest());
		assertThat(jdbc.sql("SELECT count(*) FROM password_reset_token t JOIN app_user u ON u.id = t.user_id WHERE u.email = :e")
				.param("e", email).query(Long.class).single()).isZero();
	}
}
