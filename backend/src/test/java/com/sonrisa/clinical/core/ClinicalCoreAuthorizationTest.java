package com.sonrisa.clinical.core;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import com.sonrisa.support.ApiClient;

/** 401 / 403 matrix of every clinical core endpoint; the dentist's 2xx paths are covered by the functional tests. */
class ClinicalCoreAuthorizationTest extends ClinicalCoreTestSupport {

	private record Call(String method, String path, String body) {
		ResultActions on(ApiClient client, String base) throws Exception {
			String url = base + path;
			return switch (method) {
				case "GET" -> client.get(url);
				case "POST" -> client.post(url, body);
				default -> client.put(url, body);
			};
		}
	}

	private static List<Call> calls() {
		String id = UUID.randomUUID().toString();
		return List.of(new Call("GET", "", null), new Call("POST", "", null),
				new Call("GET", "/anamnesis", null), new Call("POST", "/anamnesis", "{\"chiefComplaint\":\"x\"}"),
				new Call("GET", "/allergies", null), new Call("POST", "/allergies", "{\"substance\":\"x\"}"),
				new Call("POST", "/allergies/" + id + "/end", "{\"reason\":\"motivo ok\"}"),
				new Call("GET", "/medications", null), new Call("POST", "/medications", "{\"name\":\"x\"}"),
				new Call("POST", "/medications/" + id + "/end", "{\"reason\":\"motivo ok\"}"),
				new Call("GET", "/encounters", null), new Call("POST", "/encounters", "{\"reason\":\"x\"}"),
				new Call("GET", "/encounters/" + id, null),
				new Call("PUT", "/encounters/" + id, "{\"reason\":\"x\",\"version\":1}"),
				new Call("PUT", "/encounters/" + id + "/exam", "{}"),
				new Call("POST", "/encounters/" + id + "/procedures", "{\"description\":\"x\"}"),
				new Call("POST", "/encounters/" + id + "/close", "{\"version\":1}"),
				new Call("GET", "/addenda", null),
				new Call("POST", "/addenda", "{\"targetType\":\"ENCOUNTER\",\"targetId\":\"" + id
						+ "\",\"reason\":\"motivo ok\",\"content\":\"x\"}"));
	}

	@Test
	void anonymousIs401OnEveryEndpoint() throws Exception {
		String base = base(UUID.randomUUID().toString());
		ApiClient anonymous = client().primeCsrf();
		for (Call call : calls()) {
			call.on(anonymous, base).andExpect(status().isUnauthorized());
		}
	}

	@Test
	void adminAssistantAndUserWithoutPermissionsAreForbiddenOnEveryEndpoint() throws Exception {
		String base = base(UUID.randomUUID().toString());
		for (ApiClient client : List.of(admin(), assistant(), nobody())) {
			for (Call call : calls()) {
				call.on(client, base).andExpect(status().isForbidden());
			}
		}
	}

	@Test
	void dentistReachesTheServiceLayer() throws Exception {
		// A random patient: authorization passes and the service answers 404 (not 401/403).
		ApiClient dentist = dentist();
		dentist.get(base(UUID.randomUUID().toString())).andExpect(status().isNotFound());
		dentist.get(base(UUID.randomUUID().toString()) + "/encounters").andExpect(status().isNotFound());
	}
}
