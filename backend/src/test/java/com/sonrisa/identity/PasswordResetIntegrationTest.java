package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import com.sonrisa.identity.application.PasswordResetDelivery;
import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

/** Forgotten password with a fake delivery: nothing is ever sent. Synthetic accounts only. */
@Import(PasswordResetIntegrationTest.FakeDelivery.class)
@TestPropertySource(properties = "sonrisa.test.isolated-schema=PasswordReset")
class PasswordResetIntegrationTest extends AbstractIntegrationTest {

	static final List<String[]> SENT = new ArrayList<>();

	@TestConfiguration
	static class FakeDelivery {

		@Bean
		PasswordResetDelivery passwordResetDelivery() {
			return (email, token) -> SENT.add(new String[] { email, token });
		}
	}

	private static final String NEW_PASSWORD = "Another-Synthetic-9";

	@BeforeEach
	void clear() {
		SENT.clear();
	}

	@Test
	void theLinkWorksOnceAndOnlyItsHashIsStored() throws Exception {
		String email = createUser("DENTIST");
		ApiClient session = loggedIn(email);
		ApiClient anonymous = client().primeCsrf();

		anonymous.post("/api/auth/password-reset/request", "{\"email\":\"" + email.toUpperCase() + "\"}")
				.andExpect(status().isAccepted());
		assertThat(SENT).hasSize(1);
		String token = SENT.getFirst()[1];
		assertThat(jdbc.sql("SELECT count(*) FROM password_reset_token WHERE token_hash = :t").param("t", token)
				.query(Long.class).single()).isZero();

		// A password that breaks the policy does not spend the link.
		anonymous.post("/api/auth/password-reset/confirm", confirm(token, "short")).andExpect(status().isBadRequest());
		anonymous.post("/api/auth/password-reset/confirm", confirm(token, NEW_PASSWORD)).andExpect(status().isNoContent());
		anonymous.post("/api/auth/password-reset/confirm", confirm(token, "Third-Synthetic-7"))
				.andExpect(status().isBadRequest());

		session.get("/api/auth/me").andExpect(status().isUnauthorized());
		client().primeCsrf().login(email, PASSWORD).andExpect(status().isUnauthorized());
		client().primeCsrf().login(email, NEW_PASSWORD).andExpect(status().isOk());
	}

	@Test
	void unknownAndDisabledAccountsGetTheSameAnswerAndNothingIsSent() throws Exception {
		String disabled = createUser("ASSISTANT");
		jdbc.sql("UPDATE app_user SET enabled = false WHERE email = :e").param("e", disabled).update();
		ApiClient anonymous = client().primeCsrf();
		for (String email : new String[] { "nobody@example.test", disabled }) {
			anonymous.post("/api/auth/password-reset/request", "{\"email\":\"" + email + "\"}")
					.andExpect(status().isAccepted());
		}
		assertThat(SENT).isEmpty();
	}

	@Test
	void expiredLinksFailAndOneAccountGetsAtMostThreePerHour() throws Exception {
		String email = createUser("DENTIST");
		ApiClient anonymous = client().primeCsrf();
		for (int i = 0; i < 5; i++) {
			anonymous.post("/api/auth/password-reset/request", "{\"email\":\"" + email + "\"}")
					.andExpect(status().isAccepted());
		}
		assertThat(SENT).hasSize(3);
		jdbc.sql("""
				UPDATE password_reset_token SET created_at = now() - interval '2 hours', expires_at = now() - interval '1 hour'""")
				.update();
		anonymous.post("/api/auth/password-reset/confirm", confirm(SENT.getFirst()[1], NEW_PASSWORD))
				.andExpect(status().isBadRequest());
	}

	@Test
	void requiresTheCsrfToken() throws Exception {
		client().postWithoutCsrf("/api/auth/password-reset/request", "{\"email\":\"nobody@example.test\"}")
				.andExpect(status().isForbidden());
	}

	private static String confirm(String token, String password) {
		return "{\"token\":\"" + token + "\",\"newPassword\":\"" + password + "\"}";
	}
}
