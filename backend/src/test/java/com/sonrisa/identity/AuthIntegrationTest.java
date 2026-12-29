package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

class AuthIntegrationTest extends AbstractIntegrationTest {

	private static final String GENERIC_DETAIL = "Usuario o contraseña incorrectos.";

	@Test
	void loginSucceedsAndIssuesHardenedSessionCookie() throws Exception {
		String email = createUser("DENTIST");
		ApiClient client = client();

		MvcResult result = client.login(email, PASSWORD)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.username").value(email))
				.andExpect(jsonPath("$.roles[0]").value("DENTIST"))
				.andExpect(jsonPath("$.permissions", containsInAnyOrder("clinic:read", "patient:read", "privacy:read",
						"service:read", "appointment:read", "appointment:attend", "dashboard:read", "clinical:read",
						"clinical:write", "clinical:close", "document:read", "document:issue", "document:sign",
						"document:annul", "template:manage", "template:approve", "finance:read", "finance:tariff:propose", "finance:tariff:validate", "finance:order:write", "finance:payment:write", "finance:payment:void", "finance:refund", "finance:config:manage", "finance:expense:read", "finance:expense:write", "finance:expense:void", "finance:lab:read", "finance:lab:write", "finance:lab:pay", "finance:lab:void", "finance:report:read", "finance:report:receivables", "finance:report:export")))
				.andExpect(jsonPath("$.mustChangePassword").value(false))
				.andExpect(jsonPath("$.password").doesNotExist())
				.andExpect(jsonPath("$.passwordHash").doesNotExist())
				.andReturn();

		String sessionCookie = result.getResponse().getHeaders("Set-Cookie").stream()
				.filter(h -> h.startsWith("SESSION=")).findFirst().orElseThrow();
		assertThat(sessionCookie).contains("HttpOnly").contains("SameSite=Lax");
		assertThat(auditCount("LOGIN_SUCCESS", email)).isEqualTo(1);

		client.get("/api/auth/me").andExpect(status().isOk()).andExpect(jsonPath("$.username").value(email));
	}

	@Test
	void csrfCookieIsReadableByScriptsAndHeaderIsRequired() throws Exception {
		ApiClient client = client().primeCsrf();
		assertThat(client.xsrfToken()).isNotBlank();

		client.postWithoutCsrf("/api/auth/login", "{\"username\":\"a-user\",\"password\":\"x\"}")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.title").value("Acceso denegado"));
	}

	@Test
	void csrfTokenCookieIsNotHttpOnly() throws Exception {
		MvcResult result = mvc.perform(
				org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/public/branding"))
				.andReturn();
		// Spring Security adds the CSRF cookie as a servlet Cookie whose SameSite is an attribute;
		// MockHttpServletResponse does not render that attribute in the Set-Cookie header, so inspect the Cookie.
		jakarta.servlet.http.Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
		assertThat(cookie).isNotNull();
		assertThat(cookie.isHttpOnly()).isFalse();
		assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
		assertThat(cookie.getPath()).isEqualTo("/");
	}

	@Test
	void wrongPasswordAndUnknownUserGetTheSameGenericAnswer() throws Exception {
		String email = createUser("ASSISTANT");

		client().login(email, "Wrong-Passw0rd-123")
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value(GENERIC_DETAIL));
		client().login(uniqueEmail(), "Wrong-Passw0rd-123")
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value(GENERIC_DETAIL));

		assertThat(auditCount("LOGIN_FAILURE", email)).isEqualTo(1);
	}

	@Test
	void accountLocksAfterConfiguredAttemptsEvenWithCorrectPassword() throws Exception {
		String email = createUser("ASSISTANT");
		for (int i = 0; i < 3; i++) { // test profile: max-failed-attempts=3
			client().login(email, "Wrong-Passw0rd-123").andExpect(status().isUnauthorized());
		}

		client().login(email, PASSWORD)
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value(GENERIC_DETAIL));
		assertThat(auditCount("LOGIN_BLOCKED", email)).isEqualTo(1);
	}

	@Test
	void successfulLoginResetsFailedAttempts() throws Exception {
		String email = createUser("ASSISTANT");
		client().login(email, "Wrong-Passw0rd-123").andExpect(status().isUnauthorized());
		client().login(email, PASSWORD).andExpect(status().isOk());

		assertThat(users.findByEmail(email).orElseThrow().failedAttempts()).isZero();
	}

	@Test
	void disabledAccountCannotLogIn() throws Exception {
		String email = createUser("ASSISTANT");
		users.setEnabled(users.findByEmail(email).orElseThrow().id(), false);

		client().login(email, PASSWORD)
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value(GENERIC_DETAIL));
	}

	@Test
	void meWithoutSessionIsUnauthorized() throws Exception {
		client().get("/api/auth/me")
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.title").value("No autenticado"));
	}

	@Test
	void logoutEndsTheSessionAndIsAudited() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient client = loggedIn(email);
		String sessionId = client.sessionCookieValue();

		client.post("/api/auth/logout", null).andExpect(status().isNoContent());

		ApiClient stale = client();
		stale.primeCsrf();
		org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder me =
				org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/me")
						.cookie(new jakarta.servlet.http.Cookie("SESSION", sessionId));
		mvc.perform(me).andExpect(status().isUnauthorized());
		assertThat(auditCount("LOGOUT", email)).isEqualTo(1);
	}

	@Test
	void changePasswordRequiresCurrentPasswordAndPolicy() throws Exception {
		String email = createUser("ASSISTANT");
		ApiClient client = loggedIn(email);

		client.post("/api/auth/change-password",
				"{\"currentPassword\":\"nope-nope-nope1\",\"newPassword\":\"New-Passw0rd-12345\"}")
				.andExpect(status().isBadRequest());
		client.post("/api/auth/change-password",
				"{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"short1\"}")
				.andExpect(status().isBadRequest());
		client.post("/api/auth/change-password",
				"{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"New-Passw0rd-12345\"}")
				.andExpect(status().isNoContent());

		client().login(email, PASSWORD).andExpect(status().isUnauthorized());
		client().login(email, "New-Passw0rd-12345").andExpect(status().isOk());
		assertThat(auditCount("PASSWORD_CHANGED", email)).isEqualTo(1);
		assertThat(auditCount("PASSWORD_CHANGE_FAILED", email)).isEqualTo(1);
	}

	@Test
	void temporaryPasswordForcesChangeBeforeAnythingElse() throws Exception {
		String email = createUser(true, "ADMIN");
		ApiClient client = loggedIn(email);

		client.get("/api/auth/me").andExpect(status().isOk()).andExpect(jsonPath("$.mustChangePassword").value(true));
		client.get("/api/admin/users")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

		client.post("/api/auth/change-password",
				"{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"New-Passw0rd-12345\"}")
				.andExpect(status().isNoContent());
		client.get("/api/auth/me").andExpect(jsonPath("$.mustChangePassword").value(false));
		client.get("/api/admin/users").andExpect(status().isOk());
	}

	@Test
	void adminAuthenticatedUserListsAllPermissions() throws Exception {
		String email = createUser("ADMIN");
		loggedIn(email).get("/api/auth/me")
				.andExpect(jsonPath("$.permissions", containsInAnyOrder("user:read", "user:manage", "role:read",
						"clinic:read", "clinic:update", "audit:read", "file:read", "file:write", "patient:read",
						"patient:write", "patient:deactivate", "privacy:read", "privacy:write", "service:read",
						"service:manage", "appointment:read", "appointment:write", "dashboard:read", "template:manage",
						"professional:link", "finance:read", "finance:tariff:propose", "finance:tariff:validate", "finance:order:write", "finance:payment:write", "finance:payment:void", "finance:refund", "finance:config:manage", "finance:expense:read", "finance:expense:write", "finance:expense:void", "finance:lab:read", "finance:lab:write", "finance:lab:pay", "finance:lab:void", "finance:report:read", "finance:report:receivables", "finance:report:export",
						"messaging:read", "messaging:send", "messaging:config")));
	}
}
