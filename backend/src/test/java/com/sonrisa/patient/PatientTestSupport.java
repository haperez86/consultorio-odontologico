package com.sonrisa.patient;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

/** Helpers to build synthetic patients through the public API. */
abstract class PatientTestSupport extends AbstractIntegrationTest {

	/** The clinic's time zone: the service computes ages and "today" in it, not in the JVM zone (UTC). */
	protected static final ZoneId CLINIC_ZONE = ZoneId.of("America/Bogota");

	@Autowired
	protected JsonMapper json;

	/** Random 10-letter token, unique enough to isolate a test's patients inside the shared schema. */
	protected static String unique() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 10; i++) {
			sb.append((char) ('a' + ThreadLocalRandom.current().nextInt(26)));
		}
		return sb.toString();
	}

	/** Random numeric document number. */
	protected static String doc() {
		return String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L));
	}

	/** Body with synthetic defaults; pairs of (key, value) override them and a {@code null} value removes the key. */
	protected String patient(Object... overrides) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("documentType", "CC");
		body.put("documentNumber", doc());
		body.put("firstName", "Paciente");
		body.put("lastName", "Prueba");
		body.put("birthDate", "1990-05-10");
		body.put("phone", "300 000 0000");
		return with(body, overrides);
	}

	protected String representative(Object... overrides) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("fullName", "Representante Prueba");
		body.put("documentType", "CC");
		body.put("documentNumber", doc());
		body.put("relationship", "Madre");
		body.put("phone", "300 111 2222");
		return with(body, overrides);
	}

	private String with(Map<String, Object> body, Object[] overrides) {
		for (int i = 0; i < overrides.length; i += 2) {
			if (overrides[i + 1] == null) {
				body.remove((String) overrides[i]);
			}
			else {
				body.put((String) overrides[i], overrides[i + 1]);
			}
		}
		return json.writeValueAsString(body);
	}

	protected static String idOf(ResultActions result) throws Exception {
		String body = result.andReturn().getResponse().getContentAsString();
		return body.replaceFirst("(?s).*?\"id\":\"([^\"]+)\".*", "$1");
	}

	protected String createPatient(ApiClient client, Object... overrides) throws Exception {
		return idOf(client.post("/api/patients", patient(overrides)));
	}

	protected static String lastName(String unique) {
		return "Pérez" + unique;
	}

	protected ApiClient assistant() throws Exception {
		return loggedIn(createUser("ASSISTANT"));
	}

	protected ApiClient admin() throws Exception {
		return loggedIn(createUser("ADMIN"));
	}

	protected ApiClient dentist() throws Exception {
		return loggedIn(createUser("DENTIST"));
	}

	/** A user with no role, hence no permission at all. */
	protected ApiClient withoutPermissions() throws Exception {
		return loggedIn(createUser());
	}

	protected static String randomId() {
		return UUID.randomUUID().toString();
	}
}
