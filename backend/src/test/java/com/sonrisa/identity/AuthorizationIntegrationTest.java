package com.sonrisa.identity;

import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

class AuthorizationIntegrationTest extends AbstractIntegrationTest {

	@Test
	void adminEndpointsRequireASession() throws Exception {
		client().get("/api/admin/users").andExpect(status().isUnauthorized());
		client().get("/api/admin/roles").andExpect(status().isUnauthorized());
		client().get("/api/admin/audit-events").andExpect(status().isUnauthorized());
	}

	@Test
	void assistantWithoutPermissionGetsForbidden() throws Exception {
		ApiClient client = loggedIn(createUser("ASSISTANT"));

		client.get("/api/admin/users").andExpect(status().isForbidden());
		client.get("/api/admin/roles").andExpect(status().isForbidden());
		client.get("/api/admin/audit-events").andExpect(status().isForbidden());
		client.post("/api/admin/users",
				"{\"username\":\"x-user\",\"email\":\"x@example.test\",\"displayName\":\"X\",\"roles\":[\"ASSISTANT\"]}")
				.andExpect(status().isForbidden());
	}

	@Test
	void adminWithPermissionGetsOk() throws Exception {
		ApiClient client = loggedIn(createUser("ADMIN"));

		client.get("/api/admin/users").andExpect(status().isOk());
		client.get("/api/admin/roles").andExpect(status().isOk())
				.andExpect(jsonPath("$[*].code", hasItems("ADMIN", "DENTIST", "ASSISTANT")));
		client.get("/api/admin/audit-events").andExpect(status().isOk());
	}

	@Test
	void stateChangingRequestsNeedTheCsrfHeaderEvenWhenAuthenticated() throws Exception {
		ApiClient client = loggedIn(createUser("ADMIN"));

		client.postWithoutCsrf("/api/admin/users",
				"{\"username\":\"x-user\",\"email\":\"x@example.test\",\"displayName\":\"X\",\"roles\":[\"ASSISTANT\"]}")
				.andExpect(status().isForbidden());
	}

	@Test
	void undeclaredRoutesAreDeniedByDefault() throws Exception {
		client().get("/api/not-declared").andExpect(status().isUnauthorized());
		client().get("/actuator/env").andExpect(status().isUnauthorized());

		ApiClient admin = loggedIn(createUser("ADMIN"));
		admin.get("/api/not-declared").andExpect(status().isForbidden());
		admin.get("/actuator/env").andExpect(status().isForbidden());
	}

	@Test
	void brandingIsPublicAndExposesOnlyDisplayNames() throws Exception {
		client().get("/api/public/branding")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.productName").value("Sonrisa"))
				.andExpect(jsonPath("$.clinicName").value("Salud & Estética Dental"))
				.andExpect(jsonPath("$.length()").value(2));
	}

	@Test
	void errorsAreProblemDetailsInSpanish() throws Exception {
		client().get("/api/admin/users")
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.detail").value("Debe iniciar sesión para continuar."));
		loggedIn(createUser("ASSISTANT")).get("/api/admin/users")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.detail").value("No tiene permisos para realizar esta acción."));
	}
}
