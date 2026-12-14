package com.sonrisa.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

import tools.jackson.databind.json.JsonMapper;

/** A professional registration cannot be shared by two active profiles; the refusal is a business error, never raw SQL. */
class ProfessionalLicenseIntegrationTest extends AbstractIntegrationTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String DUPLICATE = "Ya existe otro perfil profesional activo con el mismo número de registro profesional.";

	private String body(String name, String license) {
		return "{\"fullName\":\"" + name + "\"" + (license == null ? "" : ",\"licenseNumber\":\"" + license + "\"") + "}";
	}

	private String create(ApiClient admin, String name, String license) throws Exception {
		String response = admin.post("/api/clinic/professionals", body(name, license)).andExpect(status().isCreated()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
		return JSON.readTree(response).get("id").asString();
	}

	private String license() {
		return "RP-" + java.util.UUID.randomUUID().toString().substring(0, 8);
	}

	@Test
	void aDuplicateRegistrationIsRefusedOnCreateWithoutExposingTheDatabaseError() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String license = license();
		create(admin, "Profesional A", license);

		admin.post("/api/clinic/professionals", body("Profesional B", license.toLowerCase() + "  ")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(DUPLICATE)).andExpect(jsonPath("$.detail").value(not(containsString("constraint"))));
		assertThat(jdbc.sql("SELECT count(*) FROM clinic_professional WHERE lower(btrim(license_number)) = lower(:l)").param("l", license)
				.query(Long.class).single()).isEqualTo(1);

		// profiles without a registration are not constrained
		create(admin, "Sin registro 1", null);
		create(admin, "Sin registro 2", null);
	}

	@Test
	void reactivatingAProfileWithADuplicateRegistrationIsABusinessError() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String license = license();
		String first = create(admin, "Profesional A", license);
		admin.post("/api/clinic/professionals/" + first + "/deactivate", null).andExpect(status().isOk());
		String second = create(admin, "Profesional B", license); // free while the first is inactive

		admin.post("/api/clinic/professionals/" + first + "/activate", null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(DUPLICATE));
		assertThat(jdbc.sql("SELECT active FROM clinic_professional WHERE id = CAST(:id AS uuid)").param("id", first).query(Boolean.class).single()).isFalse();

		admin.post("/api/clinic/professionals/" + second + "/deactivate", null).andExpect(status().isOk());
		admin.post("/api/clinic/professionals/" + first + "/activate", null).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
	}

	@Test
	void changingTheRegistrationOfAnActiveProfileToAUsedOneIsRefusedButInactiveOnesMayKeepIt() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		String used = license();
		create(admin, "Profesional A", used);
		String other = create(admin, "Profesional B", license());

		admin.put("/api/clinic/professionals/" + other, body("Profesional B", " " + used.toLowerCase())).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(DUPLICATE));
		admin.put("/api/clinic/professionals/" + other, body("Profesional B", license())).andExpect(status().isOk());

		admin.post("/api/clinic/professionals/" + other + "/deactivate", null).andExpect(status().isOk());
		admin.put("/api/clinic/professionals/" + other, body("Profesional B", used)).andExpect(status().isOk()); // inactive: not constrained
		admin.post("/api/clinic/professionals/" + other + "/activate", null).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(DUPLICATE));
	}

	@Test
	void twoConcurrentActivationsOfTheSameRegistrationLeaveOneActiveProfile() throws Exception {
		ApiClient admin1 = loggedIn(createUser("ADMIN"));
		ApiClient admin2 = loggedIn(createUser("ADMIN"));
		String license = license();
		String a = create(admin1, "Profesional A", license);
		admin1.post("/api/clinic/professionals/" + a + "/deactivate", null).andExpect(status().isOk());
		String b = create(admin1, "Profesional B", license);
		admin1.post("/api/clinic/professionals/" + b + "/deactivate", null).andExpect(status().isOk());

		ExecutorService pool = Executors.newFixedThreadPool(2);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Integer>> futures = new ArrayList<>();
		futures.add(pool.submit(task(start, () -> admin1.post("/api/clinic/professionals/" + a + "/activate", null).andReturn().getResponse().getStatus())));
		futures.add(pool.submit(task(start, () -> admin2.post("/api/clinic/professionals/" + b + "/activate", null).andReturn().getResponse().getStatus())));
		start.countDown();
		List<Integer> codes = new ArrayList<>();
		for (Future<Integer> f : futures) {
			codes.add(f.get());
		}
		pool.shutdownNow();
		assertThat(codes).containsExactlyInAnyOrder(200, 409);
		assertThat(jdbc.sql("SELECT count(*) FROM clinic_professional WHERE active AND license_number = :l").param("l", license).query(Long.class).single())
				.isEqualTo(1);
	}

	private static Callable<Integer> task(CountDownLatch start, Callable<Integer> work) {
		return () -> {
			start.await();
			return work.call();
		};
	}
}
