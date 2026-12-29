package com.sonrisa.identity;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

/**
 * Role matrix for the Administration module: what ADMIN, DENTIST and ASSISTANT may do over users, roles,
 * professional profiles and user-professional links. The backend is the authority; the UI only mirrors it.
 */
class AdminRoleMatrixIntegrationTest extends AbstractIntegrationTest {

	private static final String NEW_USER = "{\"username\":\"matrix\",\"email\":\"matrix@example.test\",\"displayName\":\"M\",\"roles\":[\"ASSISTANT\"]}";
	private static final String NEW_PROFESSIONAL = "{\"fullName\":\"Profesional Demo\",\"displayOrder\":1}";

	@Test
	void adminManagesUsersRolesProfessionalsAndLinks() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));

		admin.get("/api/admin/users").andExpect(status().isOk());
		admin.get("/api/admin/roles").andExpect(status().isOk());
		admin.get("/api/clinic/professionals").andExpect(status().isOk());
		admin.get("/api/clinic/professional-links").andExpect(status().isOk());
		admin.post("/api/admin/users", NEW_USER).andExpect(status().isCreated());
		admin.post("/api/clinic/professionals", NEW_PROFESSIONAL).andExpect(status().isCreated());
	}

	@Test
	void dentistAndAssistantCannotAdministerUsersRolesProfessionalsOrLinks() throws Exception {
		for (String role : new String[] { "DENTIST", "ASSISTANT" }) {
			ApiClient client = loggedIn(createUser(role));

			client.get("/api/admin/users").andExpect(status().isForbidden());
			client.get("/api/admin/roles").andExpect(status().isForbidden());
			client.post("/api/admin/users", NEW_USER).andExpect(status().isForbidden());
			client.put("/api/admin/users/" + UUID.randomUUID() + "/roles", "{\"roles\":[\"ADMIN\"]}")
					.andExpect(status().isForbidden());
			client.post("/api/admin/users/" + UUID.randomUUID() + "/deactivate", "{}").andExpect(status().isForbidden());
			client.post("/api/admin/users/" + UUID.randomUUID() + "/reset-password", "{}").andExpect(status().isForbidden());
			client.post("/api/clinic/professionals", NEW_PROFESSIONAL).andExpect(status().isForbidden());
			client.post("/api/clinic/professional-links",
					"{\"userId\":\"" + UUID.randomUUID() + "\",\"professionalId\":\"" + UUID.randomUUID() + "\"}")
					.andExpect(status().isForbidden());
			// Read access to the clinic profile list stays available to clinical roles.
			client.get("/api/clinic/professionals").andExpect(status().isOk());
		}
	}
}
