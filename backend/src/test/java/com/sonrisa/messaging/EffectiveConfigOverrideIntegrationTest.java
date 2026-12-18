package com.sonrisa.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;

import com.sonrisa.support.ApiClient;

/**
 * The connection view reports what Spring resolved, so an override from the environment (simulated here) shows up.
 * Only the two indicator switches change; real sending stays off.
 */
class EffectiveConfigOverrideIntegrationTest extends MessagingTestSupport {

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry r) {
		r.add("sonrisa.messaging.enabled", () -> "true");
		r.add("sonrisa.messaging.whatsapp.correlation-data-enabled", () -> "true");
		r.add("sonrisa.messaging.interval", () -> "PT24H");
	}

	@Test
	void anOverriddenSwitchIsReportedAsEnabledToAdminsOnly() throws Exception {
		JsonNode connection = body(admin().get("/api/messaging/connection").andExpect(status().isOk()));
		assertThat(connection.get("messagingEnabled").asBoolean()).isTrue();
		assertThat(connection.get("correlationDataEnabled").asBoolean()).isTrue();
		assertThat(connection.get("realSendEnabled").asBoolean()).isFalse();
		assertThat(connection.get("allowAnyRecipient").asBoolean()).isFalse();
		assertThat(connection.get("allowedRecipients").asInt()).isZero();

		ApiClient dentist = loggedIn(createUser("DENTIST"));
		dentist.get("/api/messaging/connection").andExpect(status().isForbidden());
	}
}
