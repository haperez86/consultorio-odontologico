package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

@TestPropertySource(properties = "sonrisa.security.login-rate-limit-attempts=3")
class LoginRateLimitIntegrationTest extends AbstractIntegrationTest {

	@Test
	void loginIsThrottledPerSourceEvenWithTheCorrectPassword() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient client = client().primeCsrf();
		for (int i = 0; i < 3; i++) {
			client.login(email, "Wrong-Passw0rd-1").andExpect(status().isUnauthorized());
		}
		client.login(email, PASSWORD).andExpect(status().isTooManyRequests());
		// the throttled attempt never reached the credential check, so it is not an extra failure or login
		assertThat(auditCount("LOGIN_SUCCESS", email)).isZero();
	}
}
