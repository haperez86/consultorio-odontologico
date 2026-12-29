package com.sonrisa.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

import tools.jackson.databind.json.JsonMapper;

/** Sign-in by username. Synthetic accounts only. */
class UsernameLoginIntegrationTest extends AbstractIntegrationTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private record Account(String id, String username, String password) {
	}

	private static String unique(String prefix) {
		return prefix + "." + UUID.randomUUID().toString().substring(0, 8);
	}

	private Account create(ApiClient admin, String username, String email) throws Exception {
		var body = JSON.readTree(admin.post("/api/admin/users", "{\"username\":\"" + username + "\",\"email\":\"" + email
				+ "\",\"displayName\":\"Prueba\",\"roles\":[\"ASSISTANT\"]}").andExpect(status().isCreated()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8));
		return new Account(body.get("user").get("id").asString(), body.get("user").get("username").asString(),
				body.get("temporaryPassword").asString());
	}

	@Test
	void theUsernameSignsInInAnyCaseAndTheEmailDoesNot() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String email = unique("contacto") + "@example.test";
		Account account = create(admin, unique("maria"), email);

		client().login(account.username().toUpperCase(), account.password()).andExpect(status().isOk())
				.andExpect(jsonPath("$.username").value(account.username()));
		client().login(email, account.password()).andExpect(status().isUnauthorized());
	}

	@Test
	void theEmailIsOptionalAndTheFormatOfTheUsernameIsEnforced() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		Account account = create(admin, unique("sin-correo"), "");
		client().login(account.username(), account.password()).andExpect(status().isOk());

		for (String invalid : new String[] { "ab", "a".repeat(41), "maría", "con espacio", "nombre@dominio" }) {
			admin.post("/api/admin/users", "{\"username\":\"" + invalid + "\",\"displayName\":\"X\",\"roles\":[\"ASSISTANT\"]}")
					.andExpect(status().isBadRequest());
		}
	}

	@Test
	void theAdministratorRenamesAnAccountAndItsSessionsEnd() throws Exception {
		String adminName = createUser("ADMIN");
		ApiClient admin = loggedIn(adminName);
		Account account = create(admin, unique("antes"), "");
		ApiClient own = client();
		own.login(account.username(), account.password()).andExpect(status().isOk());
		String renamed = unique("despues");

		admin.put("/api/admin/users/" + account.id() + "/username", "{\"username\":\"" + renamed.toUpperCase() + "\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.username").value(renamed))
				.andExpect(jsonPath("$.roles[0]").value("ASSISTANT"));

		own.get("/api/auth/me").andExpect(status().isUnauthorized());
		client().login(account.username(), account.password()).andExpect(status().isUnauthorized());
		client().login(renamed, account.password()).andExpect(status().isOk());
		assertThat(auditCount("USER_USERNAME_CHANGED", adminName)).isEqualTo(1);
		admin.put("/api/admin/users/" + account.id() + "/username", "{\"username\":\"" + adminName + "\"}")
				.andExpect(status().isConflict());
	}

	@Test
	void aRoleWithoutThePermissionCannotRename() throws Exception {
		String assistant = createUser("ASSISTANT");
		loggedIn(createUser("DENTIST")).put("/api/admin/users/" + accountIdOf(assistant) + "/username", "{\"username\":\"other\"}")
				.andExpect(status().isForbidden());
	}

	@Test
	void whatWasTypedForAnUnknownAccountIsAuditedUnlessItCouldBeAPassword() throws Exception {
		String unknown = "nadie.sin.cuenta";
		client().login(unknown, "Wrong-Passw0rd-1").andExpect(status().isUnauthorized());
		client().login("looks-like-a-password-123", "Wrong-Passw0rd-1").andExpect(status().isUnauthorized());

		assertThat(auditCount("LOGIN_FAILURE", unknown)).isEqualTo(1);
		assertThat(auditCount("LOGIN_FAILURE", "looks-like-a-password-123")).isZero();
	}
}
