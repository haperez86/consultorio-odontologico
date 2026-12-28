package com.sonrisa.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

import com.sonrisa.catalog.application.CatalogService;
import com.sonrisa.catalog.application.ServiceSummary;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

class CatalogIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private CatalogService catalog;

	private static String name() {
		StringBuilder sb = new StringBuilder("Servicio ");
		for (int i = 0; i < 10; i++) {
			sb.append((char) ('a' + ThreadLocalRandom.current().nextInt(26)));
		}
		return sb.toString();
	}

	private static String body(String name, String extra) {
		return "{\"name\":\"" + name + "\"" + (extra == null ? "" : "," + extra) + "}";
	}

	private static String idOf(org.springframework.test.web.servlet.ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString().replaceFirst("(?s).*?\"id\":\"([^\"]+)\".*", "$1");
	}

	// ---- seed -------------------------------------------------------------------------------------

	@Test
	void migrationSeedsOnlyTheEightNamesWithoutPriceDurationOrDescription() {
		assertThat(jdbc.sql("""
				SELECT count(*) FROM service WHERE name IN ('Prótesis removibles', 'Prótesis fija', 'Resinas',
				       'Aclaramiento dental', 'Extracciones', 'Limpiezas', 'Ortodoncia', 'Endodoncia (tratamiento de conductos)')
				  AND active AND suggested_duration_minutes IS NULL AND reference_price IS NULL
				  AND price_type IS NULL AND description IS NULL AND category IS NULL""")
				.query(Long.class).single()).isEqualTo(8);
	}

	// ---- authorization ----------------------------------------------------------------------------

	@Test
	void anonymousIs401AndNoPermissionIs403() throws Exception {
		String id = UUID.randomUUID().toString();
		ApiClient anonymous = client().primeCsrf();
		anonymous.get("/api/services").andExpect(status().isUnauthorized());
		anonymous.get("/api/services/" + id).andExpect(status().isUnauthorized());
		anonymous.post("/api/services", body("X", null)).andExpect(status().isUnauthorized());
		anonymous.put("/api/services/" + id, body("X", null)).andExpect(status().isUnauthorized());
		anonymous.post("/api/services/" + id + "/deactivate", null).andExpect(status().isUnauthorized());
		anonymous.post("/api/services/" + id + "/activate", null).andExpect(status().isUnauthorized());
		ApiClient nobody = loggedIn(createUser());
		nobody.get("/api/services").andExpect(status().isForbidden());
		nobody.get("/api/services/" + id).andExpect(status().isForbidden());
		nobody.post("/api/services", body("X", null)).andExpect(status().isForbidden());
	}

	@Test
	void assistantAndDentistReadButCannotManage() throws Exception {
		String id = idOf(loggedIn(createUser("ADMIN")).post("/api/services", body(name(), null)).andExpect(status().isCreated()));
		for (String role : new String[] { "ASSISTANT", "DENTIST" }) {
			ApiClient user = loggedIn(createUser(role));
			user.get("/api/services").andExpect(status().isOk());
			user.get("/api/services/" + id).andExpect(status().isOk());
			user.post("/api/services", body(name(), null)).andExpect(status().isForbidden());
			user.put("/api/services/" + id, body(name(), null)).andExpect(status().isForbidden());
			user.post("/api/services/" + id + "/deactivate", null).andExpect(status().isForbidden());
			user.post("/api/services/" + id + "/activate", null).andExpect(status().isForbidden());
		}
		assertThat(jdbc.sql("SELECT active FROM service WHERE id = :id").param("id", UUID.fromString(id))
				.query(Boolean.class).single()).isTrue();
	}

	@Test
	void referencePriceIsOnlyVisibleToThoseWhoManageTheCatalog() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String id = idOf(admin.post("/api/services", body(name(), "\"referencePrice\":150000.50,\"priceType\":\"FROM\""))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.referencePrice").value(150000.5)));
		admin.get("/api/services/" + id).andExpect(jsonPath("$.referencePrice").value(150000.5))
				.andExpect(jsonPath("$.priceType").value("FROM"));
		admin.get("/api/services").andExpect(jsonPath("$[?(@.id=='" + id + "')].referencePrice").value(150000.5));
		for (String role : new String[] { "ASSISTANT", "DENTIST" }) {
			ApiClient user = loggedIn(createUser(role));
			user.get("/api/services/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.referencePrice").doesNotExist())
					.andExpect(jsonPath("$.priceType").value("FROM"));
			user.get("/api/services").andExpect(jsonPath("$[?(@.id=='" + id + "')].referencePrice").value(org.hamcrest.Matchers.contains(org.hamcrest.Matchers.nullValue())));
		}
	}

	// ---- CRUD -------------------------------------------------------------------------------------

	@Test
	void adminCreatesUpdatesAndTogglesAServiceWithAudit() throws Exception {
		String email = createUser("ADMIN");
		ApiClient admin = loggedIn(email);
		String name = name();
		String id = idOf(admin.post("/api/services", body("  " + name.replace(" ", "   ") + " ",
				"\"description\":\"Descripción de prueba\",\"category\":\"Categoría de prueba\",\"suggestedDurationMinutes\":45"))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.name").value(name))
				.andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.suggestedDurationMinutes").value(45))
				.andExpect(jsonPath("$.description").value("Descripción de prueba"))
				.andExpect(jsonPath("$.referencePrice").doesNotExist()).andExpect(jsonPath("$.priceType").doesNotExist()));
		String renamed = name + " editado";
		admin.put("/api/services/" + id, body(renamed, "\"suggestedDurationMinutes\":60,\"referencePrice\":0"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.name").value(renamed))
				.andExpect(jsonPath("$.description").doesNotExist()).andExpect(jsonPath("$.referencePrice").value(0));
		admin.post("/api/services/" + id + "/deactivate", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(false));
		admin.post("/api/services/" + id + "/deactivate", null).andExpect(status().isOk());
		admin.post("/api/services/" + id + "/activate", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(true));
		assertThat(auditCount("SERVICE_CHANGED", email)).isEqualTo(4); // created, updated, deactivated, activated
		String details = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE actor_email = :e")
				.param("e", email).query(String.class).single();
		assertThat(details).contains("changedFields", "name", "referencePrice").doesNotContain("Descripción de prueba");
		// Same values again: nothing changed, nothing audited.
		admin.put("/api/services/" + id, body(renamed, "\"suggestedDurationMinutes\":60,\"referencePrice\":0.00"))
				.andExpect(status().isOk());
		assertThat(auditCount("SERVICE_CHANGED", email)).isEqualTo(4);
	}

	@Test
	void uniqueNameIsCaseAndWhitespaceInsensitive() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String name = name();
		String id = idOf(admin.post("/api/services", body(name, null)).andExpect(status().isCreated()));
		for (String clash : new String[] { name.toUpperCase(), "  " + name.replace(" ", "    ") + "  " }) {
			admin.post("/api/services", body(clash, null)).andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value("Ya existe un servicio con ese nombre."));
		}
		admin.post("/api/services", body("Resinas", null)).andExpect(status().isConflict());
		String other = idOf(admin.post("/api/services", body(name(), null)).andExpect(status().isCreated()));
		admin.put("/api/services/" + other, body(name.toLowerCase(), null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Ya existe un servicio con ese nombre."));
		// Renaming a service to its own name with other casing is allowed.
		admin.put("/api/services/" + id, body(name.toUpperCase(), null)).andExpect(status().isOk());
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO service (id, name, name_key) VALUES (:id, 'x', :k)")
				.param("id", UUID.randomUUID()).param("k", name.toLowerCase()).update())
				.isInstanceOf(DataAccessException.class);
	}

	@Test
	void validationRejectsBadInput() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		admin.post("/api/services", "{}").andExpect(status().isBadRequest());
		admin.post("/api/services", body(" ", null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0]").value("name: El nombre del servicio es obligatorio."));
		admin.post("/api/services", body("x".repeat(121), null)).andExpect(status().isBadRequest());
		admin.post("/api/services", body(name(), "\"suggestedDurationMinutes\":4")).andExpect(status().isBadRequest());
		admin.post("/api/services", body(name(), "\"suggestedDurationMinutes\":481")).andExpect(status().isBadRequest());
		admin.post("/api/services", body(name(), "\"suggestedDurationMinutes\":5")).andExpect(status().isCreated());
		admin.post("/api/services", body(name(), "\"suggestedDurationMinutes\":480")).andExpect(status().isCreated());
		admin.post("/api/services", body(name(), "\"priceType\":\"CHEAP\"")).andExpect(status().isBadRequest());
		for (String type : new String[] { "FIXED", "FROM", "PER_UNIT", "PER_SESSION", "VARIABLE" }) {
			admin.post("/api/services", body(name(), "\"priceType\":\"" + type + "\"")).andExpect(status().isCreated());
		}
		admin.post("/api/services", body(name(), "\"referencePrice\":-1")).andExpect(status().isBadRequest());
		admin.post("/api/services", body(name(), "\"referencePrice\":1.234")).andExpect(status().isBadRequest());
		admin.post("/api/services", body(name(), "\"description\":\"" + "x".repeat(501) + "\"")).andExpect(status().isBadRequest());
		admin.post("/api/services", body(name(), "\"category\":\"" + "x".repeat(61) + "\"")).andExpect(status().isBadRequest());
		admin.post("/api/services", body("Servicio\\u0000 raro", null)).andExpect(status().isBadRequest());
	}

	@Test
	void unknownServiceIs404() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String id = UUID.randomUUID().toString();
		admin.get("/api/services/" + id).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.detail").value("El servicio no existe."));
		admin.put("/api/services/" + id, body(name(), null)).andExpect(status().isNotFound());
		admin.post("/api/services/" + id + "/deactivate", null).andExpect(status().isNotFound());
		admin.post("/api/services/" + id + "/activate", null).andExpect(status().isNotFound());
	}

	@Test
	void listFiltersByActiveAndOrdersByCategoryThenName() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String cat = "Cat" + name().substring(9);
		String b = idOf(admin.post("/api/services", body("Beta " + cat, "\"category\":\"" + cat + "\"")).andExpect(status().isCreated()));
		String a = idOf(admin.post("/api/services", body("Alfa " + cat, "\"category\":\"" + cat + "\"")).andExpect(status().isCreated()));
		admin.post("/api/services/" + b + "/deactivate", null).andExpect(status().isOk());
		admin.get("/api/services").andExpect(jsonPath("$[*].id").value(hasItem(a))).andExpect(jsonPath("$[*].id").value(hasItem(b)));
		admin.get("/api/services?active=true").andExpect(jsonPath("$[*].id").value(hasItem(a)))
				.andExpect(jsonPath("$[?(@.id=='" + b + "')]").isEmpty());
		admin.get("/api/services?active=false").andExpect(jsonPath("$[?(@.id=='" + b + "')]").isNotEmpty())
				.andExpect(jsonPath("$[?(@.id=='" + a + "')]").isEmpty());
		admin.get("/api/services?category-order=1").andExpect(status().isOk());
		var all = admin.get("/api/services").andReturn().getResponse().getContentAsString();
		assertThat(all.indexOf(a)).isLessThan(all.indexOf(b));
		admin.get("/api/services?active=maybe").andExpect(status().isBadRequest());
	}

	// ---- API for other modules --------------------------------------------------------------------

	@Test
	void summariesAndRequireActive() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String active = idOf(admin.post("/api/services", body(name(), "\"suggestedDurationMinutes\":30")).andExpect(status().isCreated()));
		String inactive = idOf(admin.post("/api/services", body(name(), null)).andExpect(status().isCreated()));
		admin.post("/api/services/" + inactive + "/deactivate", null).andExpect(status().isOk());
		UUID unknown = UUID.randomUUID();

		var summaries = catalog.summaries(List.of(UUID.fromString(active), UUID.fromString(inactive), unknown));
		assertThat(summaries).hasSize(2);
		ServiceSummary summary = summaries.get(UUID.fromString(active));
		assertThat(summary.suggestedDurationMinutes()).isEqualTo(30);
		assertThat(summary.active()).isTrue();
		assertThat(summaries.get(UUID.fromString(inactive)).active()).isFalse();
		assertThat(summaries.get(UUID.fromString(inactive)).suggestedDurationMinutes()).isNull();
		assertThat(catalog.summaries(List.of())).isEmpty();
		assertThat(catalog.requireActive(UUID.fromString(active)).id()).isEqualTo(UUID.fromString(active));
		assertThatThrownBy(() -> catalog.requireActive(UUID.fromString(inactive)))
				.isInstanceOf(ApiException.class).hasMessage("El servicio está inactivo.");
		assertThatThrownBy(() -> catalog.requireActive(unknown)).isInstanceOf(ApiException.class)
				.hasMessage("El servicio no existe.");
		admin.get("/api/services").andExpect(jsonPath("$", org.hamcrest.Matchers.not(hasSize(0))));
	}
}
