package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import jakarta.servlet.http.Cookie;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

/** Session lifecycle: no anonymous sessions, fixation, inactivity expiry and reuse after logout. */
class SessionHardeningIntegrationTest extends AbstractIntegrationTest {

	private long sessionRows() {
		return jdbc.sql("SELECT count(*) FROM spring_session").query(Long.class).single();
	}

	@Test
	void anonymousRejectedRequestsDoNotCreateSessions() throws Exception {
		long before = sessionRows();
		for (String url : new String[] { "/api/auth/me", "/api/admin/users", "/api/clinic", "/api/does-not-exist" }) {
			MvcResult result = mvc.perform(MockMvcRequestBuilders.get(url)).andExpect(status().isUnauthorized())
					.andReturn();
			assertThat(result.getResponse().getCookie("SESSION")).as("SESSION cookie for " + url).isNull();
		}
		assertThat(sessionRows()).isEqualTo(before);
	}

	@Test
	void publicEndpointsDoNotCreateSessions() throws Exception {
		long before = sessionRows();
		for (String url : new String[] { "/api/public/branding", "/actuator/health" }) {
			MvcResult result = mvc.perform(MockMvcRequestBuilders.get(url)).andExpect(status().isOk()).andReturn();
			assertThat(result.getResponse().getCookie("SESSION")).as("SESSION cookie for " + url).isNull();
		}
		assertThat(sessionRows()).isEqualTo(before);
	}

	@Test
	void failedLoginDoesNotCreateASession() throws Exception {
		long before = sessionRows();
		client().login(uniqueEmail(), "Wrong-Passw0rd-1").andExpect(status().isUnauthorized());
		assertThat(sessionRows()).isEqualTo(before);
	}

	@Test
	void loginIgnoresAForgedSessionIdAndIssuesANewOne() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient client = client().primeCsrf();
		String forged = "forged-" + java.util.UUID.randomUUID();

		MvcResult login = mvc.perform(MockMvcRequestBuilders.post("/api/auth/login")
				.contentType("application/json")
				.content("{\"username\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")
				.cookie(new Cookie("SESSION", forged), new Cookie("XSRF-TOKEN", client.xsrfToken()))
				.header("X-XSRF-TOKEN", client.xsrfToken()))
				.andExpect(status().isOk()).andReturn();

		Cookie issued = login.getResponse().getCookie("SESSION");
		assertThat(issued).isNotNull();
		assertThat(issued.getValue()).isNotEqualTo(forged);
		mvc.perform(MockMvcRequestBuilders.get("/api/auth/me").cookie(new Cookie("SESSION", forged)))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void sessionIsRotatedWhenAnExistingSessionLogsInAgain() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient client = loggedIn(email);
		String first = client.sessionCookieValue();
		client.post("/api/auth/login", "{\"username\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")
				.andExpect(status().isOk());
		assertThat(client.sessionCookieValue()).isNotEqualTo(first);
		mvc.perform(MockMvcRequestBuilders.get("/api/auth/me").cookie(new Cookie("SESSION", first)))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void inactiveSessionExpiresAndCannotBeReused() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient client = loggedIn(email);
		client.get("/api/auth/me").andExpect(status().isOk());

		jdbc.sql("UPDATE spring_session SET last_access_time = 1000, expiry_time = 2000").update();

		client.get("/api/auth/me").andExpect(status().isUnauthorized());
	}

	@Test
	void loggedOutSessionCannotBeReplayed() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient client = loggedIn(email);
		String id = client.sessionCookieValue();
		long before = sessionRows();
		client.post("/api/auth/logout", null).andExpect(status().isNoContent());

		mvc.perform(MockMvcRequestBuilders.get("/api/auth/me").cookie(new Cookie("SESSION", id)))
				.andExpect(status().isUnauthorized());
		assertThat(sessionRows()).isEqualTo(before - 1);
	}
}
