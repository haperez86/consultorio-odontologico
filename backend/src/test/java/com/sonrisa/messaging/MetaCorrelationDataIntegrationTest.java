package com.sonrisa.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;

import com.sonrisa.messaging.MetaMockServer.Reply;
import com.sonrisa.support.ApiClient;

/**
 * The same adapter with {@code correlation-data-enabled=true}: the send carries {@code biz_opaque_callback_data} and a status
 * webhook that echoes it recovers a message whose send answer was lost. The flag only adds the field; nothing else changes.
 */
class MetaCorrelationDataIntegrationTest extends MessagingTestSupport {

	private static final String APP_SECRET = "synthetic-app-secret";
	private static final MetaMockServer META = new MetaMockServer();

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("sonrisa.messaging.whatsapp.real-send-enabled", () -> "true");
		r.add("sonrisa.messaging.whatsapp.correlation-data-enabled", () -> "true");
		r.add("sonrisa.messaging.whatsapp.graph-base-url", META::baseUrl);
		r.add("sonrisa.messaging.whatsapp.access-token", () -> "SYNTHETIC-ACCESS-TOKEN-DO-NOT-USE");
		r.add("sonrisa.messaging.whatsapp.phone-number-id", () -> "111222333");
		r.add("sonrisa.messaging.whatsapp.app-secret", () -> APP_SECRET);
		r.add("sonrisa.messaging.whatsapp.allowed-recipients", () -> "+57 300 000 0000");
		r.add("sonrisa.messaging.whatsapp.request-timeout", () -> "PT1S");
	}

	@AfterAll
	static void stopMock() {
		META.stop();
	}

	@BeforeEach
	void useMeta() {
		META.reset();
		jdbc.sql("UPDATE whatsapp_connection SET provider = 'WHATSAPP_CLOUD', status = 'PENDING'").update();
		jdbc.sql("UPDATE message_template SET approval_status = 'APPROVED'").update();
	}

	@org.junit.jupiter.api.AfterEach
	void restoreTemplates() {
		jdbc.sql("UPDATE message_template SET approval_status = 'DRAFT'").update();
	}

	@Test
	void theSendCarriesTheCorrelationValueWhenTheFlagIsOn() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		dispatcher.processDue();
		JsonNode sent = json.readTree(META.calls().get(0).body());
		assertThat(sent.get("biz_opaque_callback_data").asString()).isEqualTo("CREATED_NOTICE:" + appointment);
		// the rest of the contract is identical to the default one
		assertThat(sent.get("type").asString()).isEqualTo("template");
		assertThat(sent.get("template").get("components").get(0).get("parameters")).hasSize(4);
	}

	@Test
	void aLostAnswerIsRecoveredByAStatusThatEchoesTheCorrelationValue() throws Exception {
		META.respond(c -> new Reply(200, "{\"messages\":[{\"id\":\"wamid.LOST\"}]}", 2500));
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());

		dispatcher.processDue();
		dispatcher.processDue();

		assertThat(META.calls()).hasSize(1);
		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("status").asString()).isEqualTo("FAILED");
		assertThat(message.get("errorCode").asString()).isEqualTo("OUTCOME_UNKNOWN");

		String payload = "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":\"messages\",\"value\":{"
				+ "\"messaging_product\":\"whatsapp\",\"statuses\":[{\"id\":\"wamid.LOST\",\"status\":\"delivered\",\"timestamp\":\"1893456000\","
				+ "\"biz_opaque_callback_data\":\"CREATED_NOTICE:" + appointment + "\"}]}}]}]}";
		mvc.perform(post("/api/public/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(payload)
				.header("X-Hub-Signature-256", sign(payload))).andExpect(status().isOk());

		JsonNode healed = onlyMessage(admin(), appointment);
		assertThat(healed.get("status").asString()).isEqualTo("DELIVERED");
		assertThat(healed.get("providerMessageId").asString()).isEqualTo("wamid.LOST");
		assertThat(healed.get("errorCode").isNull()).isTrue();
	}

	private static String sign(String payload) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(APP_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
	}
}
