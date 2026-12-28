package com.sonrisa.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

// Needs its own schema: it asserts the seeded state of the clinic (no professionals yet), and other
// classes sharing the cached context leave professionals behind when they run first.
@org.springframework.test.context.TestPropertySource(properties = "sonrisa.test.isolated-schema=ClinicIntegrationTest")
class ClinicIntegrationTest extends AbstractIntegrationTest {

	private static final String FULL = """
			{"displayName":"Salud & Estética Dental","legalName":"Razón social de prueba","tagline":"Lema de prueba",
			 "phone":"+57 300 000 0000","email":"contacto@example.test","address":"Dirección de prueba",
			 "city":"Ciudad de prueba","primaryColor":"#111111","accentColor":"#c9a227"}""";

	private static String body(String field, String value) {
		return "{\"displayName\":\"Salud & Estética Dental\",\"" + field + "\":\"" + value + "\"}";
	}

	@Test
	void seedHasOnlyDisplayNameAndNoProfessionals() throws Exception {
		client().get("/api/public/branding")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.clinicName").value("Salud & Estética Dental"))
				.andExpect(jsonPath("$.productName").value("Sonrisa"))
				.andExpect(jsonPath("$.primaryColor").doesNotExist())
				.andExpect(jsonPath("$.accentColor").doesNotExist());
		assertThat(jdbc.sql("SELECT count(*) FROM clinic_professional").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM clinic WHERE legal_name IS NULL AND tagline IS NULL "
				+ "AND phone IS NULL AND email IS NULL AND address IS NULL AND city IS NULL "
				+ "AND primary_color IS NULL AND accent_color IS NULL").query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void adminReadsAndUpdatesAndBrandingReflectsTable() throws Exception {
		String email = createUser("ADMIN");
		ApiClient admin = loggedIn(email);
		admin.get("/api/clinic").andExpect(status().isOk())
				.andExpect(jsonPath("$.displayName").value("Salud & Estética Dental"));
		admin.put("/api/clinic", FULL).andExpect(status().isOk())
				.andExpect(jsonPath("$.city").value("Ciudad de prueba"))
				.andExpect(jsonPath("$.primaryColor").value("#111111"))
				.andExpect(jsonPath("$.accentColor").value("#C9A227"));
		client().get("/api/public/branding").andExpect(status().isOk())
				.andExpect(jsonPath("$.clinicName").value("Salud & Estética Dental"))
				.andExpect(jsonPath("$.primaryColor").value("#111111"))
				.andExpect(jsonPath("$.accentColor").value("#C9A227"))
				.andExpect(jsonPath("$.phone").doesNotExist())
				.andExpect(jsonPath("$.email").doesNotExist());
		assertThat(auditCount("CLINIC_UPDATED", email)).isEqualTo(1);
		String details = jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'CLINIC_UPDATED' "
				+ "AND actor_email = :e").param("e", email).query(String.class).single();
		assertThat(details).contains("legalName", "phone", "primaryColor").doesNotContain("Razón social de prueba",
				"contacto@example.test", "#111111");
		// Same values again: nothing changed, nothing audited.
		admin.put("/api/clinic", FULL).andExpect(status().isOk());
		assertThat(auditCount("CLINIC_UPDATED", email)).isEqualTo(1);
		// Blank optional values are cleared.
		admin.put("/api/clinic", "{\"displayName\":\"Salud & Estética Dental\",\"phone\":\"\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.phone").doesNotExist());
	}

	@Test
	void dentistAndAssistantCanReadButNotModify() throws Exception {
		for (String role : new String[] { "DENTIST", "ASSISTANT" }) {
			ApiClient user = loggedIn(createUser(role));
			user.get("/api/clinic").andExpect(status().isOk());
			user.get("/api/clinic/professionals").andExpect(status().isOk());
			user.put("/api/clinic", FULL).andExpect(status().isForbidden());
			user.post("/api/clinic/professionals", "{\"fullName\":\"Profesional de prueba\"}")
					.andExpect(status().isForbidden());
		}
	}

	@Test
	void anonymousIs401AndCsrfIsRequired() throws Exception {
		ApiClient anonymous = client().primeCsrf();
		anonymous.get("/api/clinic").andExpect(status().isUnauthorized());
		anonymous.put("/api/clinic", FULL).andExpect(status().isUnauthorized());
		client().get("/api/clinic/professionals").andExpect(status().isUnauthorized());

		ApiClient admin = loggedIn(createUser("ADMIN"));
		admin.postWithoutCsrf("/api/clinic/professionals", "{\"fullName\":\"Profesional de prueba\"}")
				.andExpect(status().isForbidden());
		// PUT without the CSRF header: ApiClient only exposes a CSRF-less POST, so use the raw MockMvc.
		org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder put = org.springframework.test.web.servlet.request.MockMvcRequestBuilders
				.put("/api/clinic").contentType("application/json").content(FULL)
				.cookie(new jakarta.servlet.http.Cookie("SESSION", admin.sessionCookieValue()))
				.cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", admin.xsrfToken()));
		mvc.perform(put).andExpect(status().isForbidden());
	}

	@Test
	void validationRejectsBadInputInSpanish() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		admin.put("/api/clinic", body("primaryColor", "red")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0]").value("primaryColor: El color principal debe tener el formato #RRGGBB."));
		admin.put("/api/clinic", body("accentColor", "#12345")).andExpect(status().isBadRequest());
		admin.put("/api/clinic", body("email", "no-es-correo")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0]").value("email: El correo electrónico no es válido."));
		admin.put("/api/clinic", body("phone", "abc")).andExpect(status().isBadRequest());
		admin.put("/api/clinic", body("city", "x".repeat(101))).andExpect(status().isBadRequest());
		admin.put("/api/clinic", "{\"displayName\":\"  \"}").andExpect(status().isBadRequest());
		admin.put("/api/clinic", "{}").andExpect(status().isBadRequest());
		admin.put("/api/clinic", "{\"displayName\":\"" + "x".repeat(151) + "\"}").andExpect(status().isBadRequest());
		client().get("/api/public/branding").andExpect(jsonPath("$.clinicName").value("Salud & Estética Dental"));
	}

	@Test
	void controlCharactersAreRejectedWith400AndAControlledMessageNeverA500() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String nul = "\\u0000";
		String bell = "\\u0007";
		String nulMessage = "El texto contiene caracteres no permitidos.";

		admin.put("/api/clinic", "{\"displayName\":\"Cl" + nul + "nica\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0]").value("displayName: " + nulMessage));
		admin.put("/api/clinic", body("tagline", "a" + nul + "b")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0]").value("tagline: " + nulMessage));
		admin.put("/api/clinic", body("city", "a" + bell)).andExpect(status().isBadRequest());
		admin.put("/api/clinic", body("address", "calle" + nul)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0]").value("address: " + nulMessage));
		admin.put("/api/clinic", body("address", "linea 1\\nlinea 2" + bell)).andExpect(status().isBadRequest());
		// A line break is only accepted in the address.
		admin.put("/api/clinic", body("address", "linea 1\\nlinea 2")).andExpect(status().isOk());
		jdbc.sql("UPDATE clinic SET address = NULL WHERE id = 1").update(); // keep the seed test independent
		admin.put("/api/clinic", body("city", "a\\nb")).andExpect(status().isBadRequest());
		admin.post("/api/clinic/professionals", "{\"fullName\":\"Dr" + nul + " Prueba\"}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0]").value("fullName: " + nulMessage));
		admin.post("/api/clinic/professionals", "{\"fullName\":\"Dr Prueba\",\"specialty\":\"x" + nul + "\"}")
				.andExpect(status().isBadRequest());
		admin.post("/api/clinic/professionals", "{\"fullName\":\"Dr Prueba\",\"licenseNumber\":\"R" + nul + "\"}")
				.andExpect(status().isBadRequest());
		admin.put("/api/clinic/professionals/" + java.util.UUID.randomUUID(),
				"{\"fullName\":\"Dr" + nul + "\"}").andExpect(status().isBadRequest());
		assertThat(jdbc.sql("SELECT count(*) FROM clinic_professional").query(Long.class).single()).isZero();
	}

	@Test
	void databaseKeepsASingleRowWithDisplayName() {
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO clinic (id, display_name) VALUES (2, 'Otra')").update())
				.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO clinic (id, display_name) VALUES (1, 'Otra')").update())
				.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinic SET display_name = '  ' WHERE id = 1").update())
				.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinic SET display_name = NULL WHERE id = 1").update())
				.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE clinic SET primary_color = 'nope' WHERE id = 1").update())
				.isInstanceOf(DataAccessException.class);
	}

	@Test
	void professionalsLifecycle() throws Exception {
		String email = createUser("ADMIN");
		ApiClient admin = loggedIn(email);
		admin.get("/api/clinic/professionals").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
		String created = admin.post("/api/clinic/professionals",
				"{\"fullName\":\"Profesional de prueba\",\"title\":\"Título de prueba\",\"licenseNumber\":\"REG-0000\",\"displayOrder\":1}")
				.andExpect(status().isCreated()).andExpect(jsonPath("$.active").value(true))
				.andExpect(jsonPath("$.specialty").doesNotExist())
				.andReturn().getResponse().getContentAsString();
		String id = created.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
		admin.put("/api/clinic/professionals/" + id, "{\"fullName\":\"Profesional editado\",\"specialty\":\"Especialidad de prueba\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Profesional editado"))
				.andExpect(jsonPath("$.licenseNumber").doesNotExist());
		admin.post("/api/clinic/professionals/" + id + "/deactivate", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(false));
		admin.post("/api/clinic/professionals/" + id + "/activate", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(true));
		admin.put("/api/clinic/professionals/00000000-0000-0000-0000-000000000000", "{\"fullName\":\"X\"}")
				.andExpect(status().isNotFound());
		admin.post("/api/clinic/professionals", "{\"fullName\":\" \"}").andExpect(status().isBadRequest());
		assertThat(auditCount("CLINIC_UPDATED", email)).isEqualTo(4);
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE actor_email = :e")
				.param("e", email).query(String.class).single();
		assertThat(details).doesNotContain("REG-0000", "Profesional de prueba");
	}
}
