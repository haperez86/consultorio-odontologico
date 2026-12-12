package com.sonrisa.clinical.visual;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.sonrisa.support.ApiClient;

/** 401 / 403 / allowed matrix of every endpoint of the visual clinical block (permissions clinical:*). */
class VisualAuthorizationTest extends VisualTestSupport {

	private record Endpoint(String method, String path, String body) {
		@Override
		public String toString() {
			return method + " " + path;
		}
	}

	private List<Endpoint> endpoints() {
		String p = "/api/patients/" + UUID.randomUUID() + "/clinical-record";
		String id = UUID.randomUUID().toString();
		String enc = UUID.randomUUID().toString();
		// Bodies are valid: argument validation runs before the method security check.
		String finding = "{\"encounterId\":\"" + enc + "\",\"toothCode\":16,\"surface\":\"O\",\"conditionCode\":\"CARIES\"}";
		String diagnosis = "{\"encounterId\":\"" + enc + "\",\"description\":\"Texto de prueba\"}";
		String item = "{\"description\":\"Ítem de prueba\"}";
		return List.of(
				new Endpoint("GET", "/api/clinical/tooth-conditions", null),
				new Endpoint("GET", p + "/odontogram", null),
				new Endpoint("GET", p + "/odontogram/teeth/16/history", null),
				new Endpoint("POST", p + "/odontogram/findings", finding),
				new Endpoint("GET", p + "/diagnoses", null),
				new Endpoint("GET", p + "/diagnoses/" + id + "/history", null),
				new Endpoint("POST", p + "/diagnoses", diagnosis),
				new Endpoint("POST", p + "/diagnoses/" + id + "/revise", diagnosis),
				new Endpoint("GET", p + "/treatment-plans", null),
				new Endpoint("GET", p + "/treatment-plans/" + id, null),
				new Endpoint("POST", p + "/treatment-plans", "{\"title\":\"Plan de prueba\"}"),
				new Endpoint("PUT", p + "/treatment-plans/" + id, "{\"title\":\"Plan de prueba\",\"version\":1}"),
				new Endpoint("POST", p + "/treatment-plans/" + id + "/status", "{\"to\":\"CANCELADO\"}"),
				new Endpoint("POST", p + "/treatment-plans/" + id + "/items", item),
				new Endpoint("PUT", p + "/treatment-plans/" + id + "/items/" + enc,
						"{\"description\":\"Ítem de prueba\",\"version\":1}"),
				new Endpoint("POST", p + "/treatment-plans/" + id + "/items/" + enc + "/cancel", "{}"),
				new Endpoint("GET", p + "/timeline", null));
	}

	private static org.springframework.test.web.servlet.ResultActions call(ApiClient client, Endpoint e)
			throws Exception {
		return switch (e.method()) {
			case "GET" -> client.get(e.path());
			case "POST" -> client.post(e.path(), e.body());
			default -> client.put(e.path(), e.body());
		};
	}

	@Test
	void anonymousIs401OnEveryEndpoint() throws Exception {
		ApiClient anonymous = client().primeCsrf();
		for (Endpoint e : endpoints()) {
			call(anonymous, e).andExpect(status().isUnauthorized());
		}
	}

	@Test
	void adminAssistantAndRoleLessUsersAre403OnEveryEndpoint() throws Exception {
		for (ApiClient who : List.of(admin(), assistant(), loggedIn(createUser()))) {
			for (Endpoint e : endpoints()) {
				call(who, e).andExpect(status().isForbidden());
			}
		}
	}

	@Test
	void dentistPassesTheSecurityCheckOfEveryEndpoint() throws Exception {
		ApiClient dentist = newDentist().client();
		for (Endpoint e : endpoints()) {
			int code = call(dentist, e).andReturn().getResponse().getStatus();
			// Random ids do not exist: any answer except 401/403 proves the permission check let it through.
			assertThat(code).as(e.toString()).isNotIn(401, 403);
		}
		call(dentist, endpoints().get(0)).andExpect(status().isOk());
	}
}
