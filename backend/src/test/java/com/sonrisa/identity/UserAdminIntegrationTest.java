package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.beans.factory.annotation.Autowired;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

class UserAdminIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private JsonMapper json;

	@Test
	void adminCreatesUserWithTemporaryPasswordThatMustBeChanged() throws Exception {
		String adminEmail = createUser("ADMIN");
		ApiClient admin = loggedIn(adminEmail);
		String newEmail = uniqueEmail();
		String newName = "ana." + UUID.randomUUID().toString().substring(0, 8);

		MvcResult created = admin.post("/api/admin/users",
				"{\"username\":\"" + newName.toUpperCase() + "\",\"email\":\"" + newEmail.toUpperCase() + "\",\"displayName\":\"Ana Prueba\",\"roles\":[\"ASSISTANT\"]}")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.user.email").value(newEmail))
				.andExpect(jsonPath("$.user.username").value(newName))
				.andExpect(jsonPath("$.user.mustChangePassword").value(true))
				.andExpect(jsonPath("$.user.roles[0]").value("ASSISTANT"))
				.andExpect(jsonPath("$.temporaryPassword").isNotEmpty())
				.andReturn();
		String temporaryPassword = json.readTree(created.getResponse().getContentAsString())
				.get("temporaryPassword").asString();

		ApiClient newUser = client();
		newUser.login(newName, temporaryPassword)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.mustChangePassword").value(true));
		assertThat(auditCount("USER_CREATED", adminEmail)).isEqualTo(1);
		// The temporary password must not be persisted anywhere in the audit trail.
		long leaks = jdbc.sql("SELECT count(*) FROM audit_event WHERE CAST(details AS text) LIKE :p")
				.param("p", "%" + temporaryPassword + "%").query(Long.class).single();
		assertThat(leaks).isZero();
	}

	@Test
	void duplicateUsernameOrEmailIsRejectedWithConflict() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String existing = createUser("ASSISTANT");

		admin.post("/api/admin/users",
				"{\"username\":\"" + existing.toUpperCase() + "\",\"displayName\":\"Otra\",\"roles\":[\"ASSISTANT\"]}")
				.andExpect(status().isConflict());
		String email = uniqueEmail();
		admin.post("/api/admin/users",
				"{\"username\":\"first-owner\",\"email\":\"" + email + "\",\"displayName\":\"Una\",\"roles\":[\"ASSISTANT\"]}")
				.andExpect(status().isCreated());
		admin.post("/api/admin/users",
				"{\"username\":\"second-owner\",\"email\":\"" + email + "\",\"displayName\":\"Otra\",\"roles\":[\"ASSISTANT\"]}")
				.andExpect(status().isConflict());
	}

	@Test
	void invalidRolesAndEmailAreRejected() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));

		admin.post("/api/admin/users",
				"{\"username\":\"valid-name\",\"email\":\"" + uniqueEmail() + "\",\"displayName\":\"X\",\"roles\":[\"ROOT\"]}")
				.andExpect(status().isBadRequest());
		admin.post("/api/admin/users",
				"{\"username\":\"valid-name\",\"email\":\"not-an-email\",\"displayName\":\"X\",\"roles\":[\"ASSISTANT\"]}")
				.andExpect(status().isBadRequest());
		admin.post("/api/admin/users", "{\"email\":\"\",\"displayName\":\"\",\"roles\":[]}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors").isArray());
	}

	@Test
	void changingRolesIsAuditedAndEndsTheUsersSessions() throws Exception {
		String adminEmail = createUser("ADMIN");
		ApiClient admin = loggedIn(adminEmail);
		String targetEmail = createUser("ASSISTANT");
		ApiClient target = loggedIn(targetEmail);
		UUID targetId = users.findByEmail(targetEmail).orElseThrow().id();
		target.get("/api/auth/me").andExpect(status().isOk());

		admin.put("/api/admin/users/" + targetId + "/roles", "{\"roles\":[\"ADMIN\"]}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.roles[0]").value("ADMIN"));

		target.get("/api/auth/me").andExpect(status().isUnauthorized());
		assertThat(auditCount("USER_ROLES_CHANGED", adminEmail)).isEqualTo(1);
	}

	@Test
	void deactivateBlocksLoginAndActivateRestoresIt() throws Exception {
		String adminEmail = createUser("ADMIN");
		ApiClient admin = loggedIn(adminEmail);
		String targetEmail = createUser("ASSISTANT");
		ApiClient target = loggedIn(targetEmail);
		UUID targetId = users.findByEmail(targetEmail).orElseThrow().id();

		admin.post("/api/admin/users/" + targetId + "/deactivate", null)
				.andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
		target.get("/api/auth/me").andExpect(status().isUnauthorized());
		client().login(targetEmail, PASSWORD).andExpect(status().isUnauthorized());

		admin.post("/api/admin/users/" + targetId + "/activate", null)
				.andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
		client().login(targetEmail, PASSWORD).andExpect(status().isOk());
		assertThat(auditCount("USER_DEACTIVATED", adminEmail)).isEqualTo(1);
		assertThat(auditCount("USER_ACTIVATED", adminEmail)).isEqualTo(1);
	}

	@Test
	void adminCannotDeactivateOrDemoteSelf() throws Exception {
		String adminEmail = createUser("ADMIN");
		ApiClient admin = loggedIn(adminEmail);
		UUID id = users.findByEmail(adminEmail).orElseThrow().id();

		admin.post("/api/admin/users/" + id + "/deactivate", null).andExpect(status().isConflict());
		admin.put("/api/admin/users/" + id + "/roles", "{\"roles\":[\"ASSISTANT\"]}").andExpect(status().isConflict());
	}

	@Test
	void resetPasswordIssuesNewTemporaryPasswordAndForcesChange() throws Exception {
		String adminEmail = createUser("ADMIN");
		ApiClient admin = loggedIn(adminEmail);
		String targetEmail = createUser("ASSISTANT");
		UUID targetId = users.findByEmail(targetEmail).orElseThrow().id();
		ApiClient openSession = loggedIn(targetEmail);

		MvcResult result = admin.post("/api/admin/users/" + targetId + "/reset-password", null)
				.andExpect(status().isOk()).andReturn();
		JsonNode body = json.readTree(result.getResponse().getContentAsString());
		String temporary = body.get("temporaryPassword").asString();

		openSession.get("/api/auth/me").andExpect(status().isUnauthorized());

		client().login(targetEmail, PASSWORD).andExpect(status().isUnauthorized());
		client().login(targetEmail, temporary).andExpect(status().isOk())
				.andExpect(jsonPath("$.mustChangePassword").value(true));
		assertThat(auditCount("USER_PASSWORD_RESET", adminEmail)).isEqualTo(1);
	}

	@Test
	void unknownUserIsNotFound() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		admin.post("/api/admin/users/" + UUID.randomUUID() + "/deactivate", null).andExpect(status().isNotFound());
	}

	@Test
	void listNeverExposesPasswordData() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		MvcResult result = admin.get("/api/admin/users").andExpect(status().isOk()).andReturn();
		assertThat(result.getResponse().getContentAsString()).doesNotContainIgnoringCase("passwordHash")
				.doesNotContain("$2a$");
	}
}
