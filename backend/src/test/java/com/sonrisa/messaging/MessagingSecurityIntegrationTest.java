package com.sonrisa.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

import com.sonrisa.support.ApiClient;

/** Permissions, validation, audit and the absence of secrets or personal data in responses and audit details. */
class MessagingSecurityIntegrationTest extends MessagingTestSupport {

	private static final String SETTINGS = "{\"notificationsEnabled\":true,\"notifyOnCreate\":true,\"notifyOnCancel\":false,"
			+ "\"notifyOnReschedule\":false,\"remindersEnabled\":false,\"reminderLeadMinutes\":null,"
			+ "\"sendWindowStart\":null,\"sendWindowEnd\":null,\"simulationOutcome\":\"DELIVER\"}";

	@Test
	void onlyAdminsMayUseMessagingAndEveryRoleElseIsForbidden() throws Exception {
		client().get("/api/messaging/connection").andExpect(status().isUnauthorized());
		for (String role : new String[] { "ASSISTANT", "DENTIST" }) {
			ApiClient other = loggedIn(createUser(role));
			other.get("/api/messaging/connection").andExpect(status().isForbidden());
			other.get("/api/messaging/settings").andExpect(status().isForbidden());
			other.get("/api/messaging/templates").andExpect(status().isForbidden());
			other.get("/api/messaging/messages").andExpect(status().isForbidden());
			other.put("/api/messaging/settings", SETTINGS).andExpect(status().isForbidden());
			other.put("/api/messaging/connection", "{\"provider\":\"SIMULATED\"}").andExpect(status().isForbidden());
			other.post("/api/messaging/messages/process", "{}").andExpect(status().isForbidden());
			other.post("/api/messaging/messages/" + UUID.randomUUID() + "/retry", "{}").andExpect(status().isForbidden());
			other.post("/api/messaging/messages/" + UUID.randomUUID() + "/cancel", "{}").andExpect(status().isForbidden());
		}
		ApiClient admin = admin();
		admin.get("/api/messaging/templates").andExpect(status().isOk());
		admin.post("/api/messaging/messages/" + UUID.randomUUID() + "/retry", "{}").andExpect(status().isNotFound());
	}

	@Test
	void effectiveSwitchesAreOffByDefaultAndTheResponseCarriesNoSecretsNorFilePaths() throws Exception {
		JsonNode connection = body(admin().get("/api/messaging/connection").andExpect(status().isOk()));
		assertThat(connection.get("messagingEnabled").asBoolean()).isFalse();
		assertThat(connection.get("correlationDataEnabled").asBoolean()).isFalse();
		assertThat(connection.get("realSendEnabled").asBoolean()).isFalse();
		String raw = connection.toString().toLowerCase();
		assertThat(raw).doesNotContain("env.local", ".properties", "c:\\\\", "/home/", "password", "bearer ");
		for (String key : new String[] { "accessToken", "appSecret", "webhookVerifyToken", "verifyToken", "secret" }) {
			assertThat(connection.has(key)).as(key).isFalse();
		}
		// Read-only: the connection resource cannot change either switch.
		JsonNode after = body(admin().put("/api/messaging/connection",
				"{\"provider\":\"SIMULATED\",\"messagingEnabled\":true,\"correlationDataEnabled\":true}")
				.andExpect(status().isOk()));
		assertThat(after.get("messagingEnabled").asBoolean()).isFalse();
		assertThat(after.get("correlationDataEnabled").asBoolean()).isFalse();
	}

	@Test
	void templatesAreSeededAsUnapprovedDraftsWithoutClinicalContent() throws Exception {
		JsonNode templates = body(admin().get("/api/messaging/templates").andExpect(status().isOk()));
		assertThat(templates.size()).isEqualTo(4);
		for (JsonNode t : templates) {
			assertThat(t.get("approvalStatus").asString()).isEqualTo("DRAFT");
			assertThat(t.get("category").asString()).isEqualTo("UTILITY");
			assertThat(t.get("bodyPreview").asString().toLowerCase())
					.doesNotContain("diagnóstico", "tratamiento", "resina", "extracción", "historia");
		}
	}

	@Test
	void settingsAreValidatedAndAuditedWithoutPersonalData() throws Exception {
		String email = createUser("ADMIN");
		ApiClient admin = loggedIn(email);
		admin.put("/api/messaging/settings", SETTINGS.replace("\"reminderLeadMinutes\":null", "\"reminderLeadMinutes\":0"))
				.andExpect(status().isBadRequest());
		admin.put("/api/messaging/settings", SETTINGS.replace("\"sendWindowStart\":null", "\"sendWindowStart\":\"08:00\""))
				.andExpect(status().isBadRequest());
		admin.put("/api/messaging/settings", SETTINGS.replace("\"sendWindowStart\":null,\"sendWindowEnd\":null",
				"\"sendWindowStart\":\"8am\",\"sendWindowEnd\":\"10:00\"")).andExpect(status().isBadRequest());
		JsonNode saved = body(admin.put("/api/messaging/settings", SETTINGS.replace("\"sendWindowStart\":null,\"sendWindowEnd\":null",
				"\"sendWindowStart\":\"08:00\",\"sendWindowEnd\":\"18:00\"")).andExpect(status().isOk()));
		assertThat(saved.get("notificationsEnabled").asBoolean()).isTrue();
		assertThat(saved.get("sendWindowStart").asString()).isEqualTo("08:00");
		assertThat(saved.get("maxAttempts").asInt()).isEqualTo(3);
		assertThat(auditCount("MESSAGING_SETTINGS_CHANGED", email)).isEqualTo(1);

		admin.put("/api/messaging/connection", "{\"provider\":\"WHATSAPP_CLOUD\",\"displayPhone\":\"abc\"}")
				.andExpect(status().isBadRequest());
		JsonNode connection = body(admin.put("/api/messaging/connection",
				"{\"provider\":\"WHATSAPP_CLOUD\",\"displayPhone\":\"+57 310 000 0000\",\"displayName\":\"Consultorio Demo\","
						+ "\"wabaId\":\"123\",\"phoneNumberId\":\"456\"}").andExpect(status().isOk()));
		// No token configured on the server: never CONNECTED, never an echo of any secret.
		assertThat(connection.get("status").asString()).isEqualTo("NOT_CONFIGURED");
		assertThat(connection.get("tokenConfigured").asBoolean()).isFalse();
		assertThat(connection.has("accessToken")).isFalse();
		assertThat(auditCount("MESSAGING_CONNECTION_CHANGED", email)).isEqualTo(1);
		String audit = jdbc.sql("SELECT string_agg(details::text, ' ') FROM audit_event WHERE actor_email = :e")
				.param("e", email).query(String.class).single();
		assertThat(audit).doesNotContain("310 000").doesNotContain("Consultorio Demo").doesNotContain("123");
	}

	@Test
	void messageOperationsAreAuditedWithIdentifiersOnly() throws Exception {
		enable("DELIVER");
		String assistantEmail = createUser("ASSISTANT");
		ApiClient assistant = loggedIn(assistantEmail);
		ApiClient admin = admin();
		String patient = createPatient(assistant, "Zulema", "311 222 3333");
		optIn(assistant, patient);
		String appointment = createAppointment(assistant, patient, futureSlot());
		dispatcher.processDue(Instant.now());
		assertThat(onlyMessage(admin, appointment).get("status").asString()).isEqualTo("DELIVERED");

		String details = jdbc.sql("""
				SELECT string_agg(details::text, ' ') FROM audit_event
				WHERE event_type IN ('MESSAGE_QUEUED', 'MESSAGE_SENT') AND details::text LIKE :like""")
				.param("like", "%" + appointment + "%").query(String.class).single();
		assertThat(details).contains("SIMULATED").contains("\"simulated\"");
		assertThat(details).doesNotContain("Zulema").doesNotContain("3112223333").doesNotContain("311 222").doesNotContain("Control de prueba");
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'MESSAGE_QUEUED' AND details::text LIKE :l")
				.param("l", "%" + appointment + "%").query(Long.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'MESSAGE_SENT' AND details::text LIKE :l")
				.param("l", "%" + appointment + "%").query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void theStatusHistoryIsAppendOnly() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		UUID id = UUID.fromString(onlyMessage(admin(), appointment).get("id").asString());
		org.assertj.core.api.Assertions.assertThatThrownBy(
				() -> jdbc.sql("UPDATE message_status_history SET detail = 'x' WHERE outbox_id = :id").param("id", id).update())
				.hasMessageContaining("append");
	}
}
