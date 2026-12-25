package com.sonrisa.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;

import com.sonrisa.messaging.MetaMockServer.Reply;
import com.sonrisa.support.ApiClient;

/**
 * The Meta provider end to end against a local mock of the Graph API: real HTTP, real database, no real credentials and no
 * real message. Also covers the webhook (signature, duplicates, order) and the opt-out by reply.
 */
class MetaCloudIntegrationTest extends MessagingTestSupport {

	private static final String APP_SECRET = "synthetic-app-secret";
	private static final String VERIFY = "synthetic-verify-token";
	private static final String TOKEN = "SYNTHETIC-ACCESS-TOKEN-DO-NOT-USE";
	private static final MetaMockServer META = new MetaMockServer();

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("sonrisa.messaging.whatsapp.real-send-enabled", () -> "true");
		r.add("sonrisa.messaging.whatsapp.graph-base-url", META::baseUrl);
		r.add("sonrisa.messaging.whatsapp.access-token", () -> TOKEN);
		r.add("sonrisa.messaging.whatsapp.phone-number-id", () -> "111222333");
		r.add("sonrisa.messaging.whatsapp.waba-id", () -> "444555666");
		r.add("sonrisa.messaging.whatsapp.app-secret", () -> APP_SECRET);
		r.add("sonrisa.messaging.whatsapp.webhook-verify-token", () -> VERIFY);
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
		jdbc.sql("UPDATE message_template SET approval_status = 'APPROVED', status_reason = NULL, category = 'UTILITY', quality_score = NULL, "
				+ "status_event_at = NULL, category_event_at = NULL, quality_event_at = NULL").update();
	}

	@AfterEach
	void restoreTemplates() {
		jdbc.sql("UPDATE message_template SET approval_status = 'DRAFT', status_reason = NULL, status_synced_at = NULL, category = 'UTILITY', "
				+ "quality_score = NULL, status_event_at = NULL, category_event_at = NULL, quality_event_at = NULL").update();
	}

	// ---- sending --------------------------------------------------------------------------------------

	@Test
	void anApprovedTemplateIsSentToMetaWithTheRightPayloadAndTheMetaIdIsStored() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());

		var result = dispatcher.processDue();

		assertThat(result.sent()).isEqualTo(1);
		assertThat(META.calls()).hasSize(1);
		var call = META.calls().get(0);
		assertThat(call.path()).isEqualTo("/v24.0/111222333/messages");
		assertThat(call.authorization()).isEqualTo("Bearer " + TOKEN);
		JsonNode sent = json.readTree(call.body());
		assertThat(sent.get("to").asString()).isEqualTo("573000000000");
		assertThat(sent.get("type").asString()).isEqualTo("template");
		assertThat(sent.get("template").get("name").asString()).isEqualTo("cita_confirmacion");
		assertThat(sent.get("template").get("language").get("code").asString()).isEqualTo("es");
		JsonNode params = sent.get("template").get("components").get(0).get("parameters");
		assertThat(params).hasSize(4);
		assertThat(params.get(0).get("text").asString()).isEqualTo("Paciente");
		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("status").asString()).isEqualTo("SENT");
		assertThat(message.get("providerMessageId").asString()).startsWith("wamid.TEST");
		// off by default: the field's place in the send body is not confirmed by Meta's pages, so it is not sent
		assertThat(sent.has("biz_opaque_callback_data")).isFalse();
	}

	@Test
	void aTemplateNotApprovedByMetaIsNeverSent() throws Exception {
		jdbc.sql("UPDATE message_template SET approval_status = 'PENDING'").update();
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());

		dispatcher.processDue();

		assertThat(META.calls()).isEmpty();
		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("status").asString()).isEqualTo("BLOCKED");
		assertThat(message.get("blockedReason").asString()).isEqualTo("TEMPLATE_NOT_APPROVED");
	}

	@Test
	void aRecipientOutsideTheTestListIsBlockedBeforeAnyCall() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String patient = createPatient(assistant, "Otra", "301 111 1111");
		optIn(assistant, patient);
		String appointment = createAppointment(assistant, patient, futureSlot());

		dispatcher.processDue();

		assertThat(META.calls()).isEmpty();
		assertThat(onlyMessage(admin(), appointment).get("blockedReason").asString()).isEqualTo("RECIPIENT_NOT_ALLOWED");
	}

	@Test
	void anInvalidTokenIsAPermanentFailureAndIsNotRetried() throws Exception {
		META.respond(c -> Reply.json(401, "{\"error\":{\"message\":\"Invalid OAuth access token\",\"type\":\"OAuthException\",\"code\":190}}"));
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());

		dispatcher.processDue();
		dispatcher.processDue();

		assertThat(META.calls()).hasSize(1);
		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("status").asString()).isEqualTo("FAILED");
		assertThat(message.get("errorCode").asString()).isEqualTo("AUTH_INVALID");
		assertThat(message.toString()).doesNotContain(TOKEN);
	}

	@Test
	void permissionAndTemplateErrorsArePermanentAndRateLimitsAreRetried() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		META.respond(c -> Reply.json(403, "{\"error\":{\"code\":10,\"message\":\"x\"}}"));
		String a1 = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		dispatcher.processDue();
		assertThat(onlyMessage(admin(), a1).get("errorCode").asString()).isEqualTo("PERMISSION_DENIED");

		META.respond(c -> Reply.json(400, "{\"error\":{\"code\":132001,\"message\":\"x\"}}"));
		String a2 = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		dispatcher.processDue();
		JsonNode m2 = onlyMessage(admin(), a2);
		assertThat(m2.get("status").asString()).isEqualTo("FAILED");
		assertThat(m2.get("errorCode").asString()).isEqualTo("TEMPLATE_NOT_APPROVED");

		META.respond(c -> Reply.json(429, "{\"error\":{\"code\":130429,\"message\":\"x\"}}"));
		String a3 = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		dispatcher.processDue();
		JsonNode m3 = onlyMessage(admin(), a3);
		assertThat(m3.get("status").asString()).isEqualTo("PENDING");
		assertThat(m3.get("errorCode").asString()).isEqualTo("RATE_LIMITED");
	}

	@Test
	void aMessageInterruptedWhileSendingToMetaIsNeverResentOnItsOwn() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		// The process died after claiming the message: Meta may or may not have accepted it.
		jdbc.sql("UPDATE message_outbox SET status = 'SENDING', attempts = 1, updated_at = now() - interval '1 hour' WHERE appointment_id = :a")
				.param("a", UUID.fromString(appointment)).update();

		dispatcher.processDue();
		dispatcher.processDue();

		assertThat(META.calls()).isEmpty();
		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("status").asString()).isEqualTo("FAILED");
		assertThat(message.get("errorCode").asString()).isEqualTo("OUTCOME_UNKNOWN");
		String id = message.get("id").asString();
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'MESSAGE_FAILED' AND details->>'messageId' = :m "
				+ "AND details->>'reason' = 'OUTCOME_UNKNOWN'").param("m", id).query(Long.class).single()).isEqualTo(1L);

		admin().post("/api/messaging/messages/" + id + "/retry", "{}").andExpect(status().isConflict());
		admin().post("/api/messaging/messages/" + id + "/retry?confirmUncertain=true", "{}").andExpect(status().isOk());
		dispatcher.processDue();
		assertThat(META.calls()).hasSize(1);
		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("SENT");
	}

	@Test
	void aMessageQueuedInSimulationButSentByMetaIsRecordedAsMetaAndFollowsItsStatuses() throws Exception {
		jdbc.sql("UPDATE whatsapp_connection SET provider = 'SIMULATED', status = 'SIMULATED'").update();
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		jdbc.sql("UPDATE whatsapp_connection SET provider = 'WHATSAPP_CLOUD', status = 'PENDING'").update();
		META.respond(c -> Reply.json(200, "{\"messages\":[{\"id\":\"wamid.SWITCHED\"}]}"));

		dispatcher.processDue();

		JsonNode sent = onlyMessage(admin(), appointment);
		assertThat(sent.get("provider").asString()).isEqualTo("WHATSAPP_CLOUD");
		webhook(statusPayload("wamid.SWITCHED", "failed", null, 131026)).andExpect(status().isOk());
		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("FAILED");
	}

	@Test
	void aLostAnswerIsNeverRetriedAutomaticallyAndNeedsAConfirmedManualRetry() throws Exception {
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
		String id = message.get("id").asString();

		// Without the correlation value a status for a message we never got an id for cannot be matched: it stays uncertain.
		webhook(statusPayload("wamid.LOST", "delivered", null, null)).andExpect(status().isOk());
		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("FAILED");

		// The administrator must confirm: a blind retry could send the message twice.
		admin().post("/api/messaging/messages/" + id + "/retry", "{}").andExpect(status().isConflict());
		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("FAILED");
		META.respond(c -> META.okSend());
		admin().post("/api/messaging/messages/" + id + "/retry?confirmUncertain=true", "{}").andExpect(status().isOk());
		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("PENDING");
		dispatcher.processDue();
		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("SENT");
		assertThat(META.calls()).hasSize(2);
		assertThat(jdbc.sql("SELECT count(*) FROM message_status_history WHERE outbox_id = :m AND detail LIKE '%Meta pudo haber recibido el mensaje y el reenv%duplicado%'")
				.param("m", UUID.fromString(id)).query(Long.class).single()).isEqualTo(1L);
		// both the warning (the unconfirmed attempt) and the administrator's confirmation are audited, never the claim that it did not go out
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'MESSAGE_RETRY_REQUESTED' AND outcome = 'FAILURE' "
				+ "AND details->>'messageId' = :m AND details->>'warning' = 'META_MAY_HAVE_RECEIVED_DUPLICATE_RISK' AND details->>'confirmedByAdministrator' = 'false'")
				.param("m", id).query(Long.class).single()).isEqualTo(1L);
		assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'MESSAGE_RETRY_REQUESTED' AND outcome = 'SUCCESS' "
				+ "AND details->>'messageId' = :m AND details->>'warning' = 'META_MAY_HAVE_RECEIVED_DUPLICATE_RISK' AND details->>'confirmedByAdministrator' = 'true'")
				.param("m", id).query(Long.class).single()).isEqualTo(1L);
	}

	@Test
	void aPermanentlyFailedMessageDoesNotNeedTheUncertainConfirmation() throws Exception {
		META.respond(c -> Reply.json(400, "{\"error\":{\"code\":131026,\"message\":\"x\"}}"));
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		dispatcher.processDue();
		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("errorCode").asString()).isEqualTo("RECIPIENT_INVALID");
		META.respond(c -> META.okSend());
		admin().post("/api/messaging/messages/" + message.get("id").asString() + "/retry", "{}").andExpect(status().isOk());
	}

	@Test
	void subscriptionCheckEchoesTheChallengeOnlyWithTheRightToken() throws Exception {
		mvc.perform(get("/api/public/whatsapp/webhook").param("hub.mode", "subscribe").param("hub.verify_token", VERIFY)
				.param("hub.challenge", "12345")).andExpect(status().isOk())
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string("12345"));
		mvc.perform(get("/api/public/whatsapp/webhook").param("hub.mode", "subscribe").param("hub.verify_token", "wrong")
				.param("hub.challenge", "12345")).andExpect(status().isForbidden());
		mvc.perform(get("/api/public/whatsapp/webhook").param("hub.mode", "subscribe").param("hub.challenge", "1"))
				.andExpect(status().isForbidden());
	}

	@Test
	void aNotificationWithAMissingOrWrongSignatureIsRejectedAndChangesNothing() throws Exception {
		String appointment = sentMessage("wamid.SIG");
		String payload = statusPayload("wamid.SIG", "delivered", null, null);
		mvc.perform(post("/api/public/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(payload))
				.andExpect(status().isUnauthorized());
		mvc.perform(post("/api/public/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(payload)
				.header("X-Hub-Signature-256", "sha256=" + "0".repeat(64))).andExpect(status().isUnauthorized());
		// signed with a body that differs by one character from the one sent
		mvc.perform(post("/api/public/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(payload)
				.header("X-Hub-Signature-256", sign(payload + " "))).andExpect(status().isUnauthorized());
		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("SENT");
	}

	@Test
	void deliveredAndReadAdvanceTheMessageDuplicatesAndOldEventsChangeNothing() throws Exception {
		String appointment = sentMessage("wamid.FLOW");
		ApiClient admin = admin();
		String id = onlyMessage(admin, appointment).get("id").asString();

		webhook(statusPayload("wamid.FLOW", "read", null, null)).andExpect(status().isOk());
		assertThat(onlyMessage(admin, appointment).get("status").asString()).isEqualTo("READ");
		int history = body(admin.get("/api/messaging/messages/" + id + "/history")).size();

		// duplicate, out of order (delivered after read) and a late failure: nothing moves backwards
		webhook(statusPayload("wamid.FLOW", "read", null, null)).andExpect(status().isOk());
		webhook(statusPayload("wamid.FLOW", "delivered", null, null)).andExpect(status().isOk());
		webhook(statusPayload("wamid.FLOW", "sent", null, null)).andExpect(status().isOk());
		webhook(statusPayload("wamid.FLOW", "failed", null, 131026)).andExpect(status().isOk());

		JsonNode after = onlyMessage(admin, appointment);
		assertThat(after.get("status").asString()).isEqualTo("READ");
		assertThat(body(admin.get("/api/messaging/messages/" + id + "/history")).size()).isEqualTo(history);
		assertThat(after.get("deliveredAt").isNull()).isFalse();
	}

	@Test
	void aFailedNotificationOfASentMessageRecordsTheClassifiedError() throws Exception {
		String appointment = sentMessage("wamid.FAIL");
		webhook(statusPayload("wamid.FAIL", "failed", null, 131026)).andExpect(status().isOk());
		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("status").asString()).isEqualTo("FAILED");
		assertThat(message.get("errorCode").asString()).isEqualTo("RECIPIENT_INVALID");
	}

	@Test
	void aStatusForAnUnknownMessageIsIgnored() throws Exception {
		webhook(statusPayload("wamid.NOBODY", "delivered", null, null)).andExpect(status().isOk());
	}

	@Test
	void replyingBajaWithdrawsConsentOnceAndTheQueuedMessageIsBlockedAtSendTime() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String phone = "320 555 " + ThreadLocalRandom.current().nextInt(1000, 9999);
		String patient = createPatient(assistant, "Baja", phone);
		optIn(assistant, patient);
		String appointment = createAppointment(assistant, patient, futureSlot());
		String from = "57" + phone.replace(" ", "");

		webhook(inboundPayload(from, "  Baja. ")).andExpect(status().isOk());
		webhook(inboundPayload(from, "BAJA")).andExpect(status().isOk());

		assertThat(jdbc.sql("SELECT count(*) FROM communication_preference WHERE patient_id = :p AND status = 'OPT_OUT' AND recorded_by IS NULL")
				.param("p", UUID.fromString(patient)).query(Long.class).single()).isEqualTo(1L);
		dispatcher.processDue();
		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("status").asString()).isEqualTo("BLOCKED");
		assertThat(message.get("blockedReason").asString()).isEqualTo("NO_OPT_IN");
		assertThat(META.calls()).isEmpty();
		// the preference history still loads (the row has no user)
		assistant.get("/api/patients/" + patient + "/communication-preferences").andExpect(status().isOk());
	}

	@Test
	void otherRepliesDoNotChangeConsent() throws Exception {
		ApiClient assistant = assistant();
		String phone = "321 555 " + ThreadLocalRandom.current().nextInt(1000, 9999);
		String patient = createPatient(assistant, "Texto", phone);
		optIn(assistant, patient);
		String from = "57" + phone.replace(" ", "");
		for (String text : new String[] { "Quiero cambiar mi cita", "no quiero baja de nada", "stopper", "" }) {
			webhook(inboundPayload(from, text)).andExpect(status().isOk());
		}
		assertThat(jdbc.sql("SELECT count(*) FROM communication_preference WHERE patient_id = :p AND status = 'OPT_OUT'")
				.param("p", UUID.fromString(patient)).query(Long.class).single()).isZero();
	}

	@Test
	void aTemplateStatusNotificationUpdatesTheApprovalAndPausedTemplatesAreNotSent() throws Exception {
		String payload = "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":\"message_template_status_update\","
				+ "\"value\":{\"event\":\"PAUSED\",\"message_template_name\":\"cita_confirmacion\",\"message_template_language\":\"es\",\"reason\":\"NONE\"}}]}]}";
		webhook(payload).andExpect(status().isOk());
		assertThat(jdbc.sql("SELECT approval_status FROM message_template WHERE meta_name = 'cita_confirmacion'").query(String.class).single())
				.isEqualTo("PAUSED");
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		dispatcher.processDue();
		assertThat(META.calls()).isEmpty();
		assertThat(onlyMessage(admin(), appointment).get("blockedReason").asString()).isEqualTo("TEMPLATE_NOT_APPROVED");
	}

	@Test
	void templateEventsWithAHyphenatedOrRegionalLanguageResolveTheStoredTemplate() throws Exception {
		for (String language : new String[] { "es-CO", "es_CO", "ES", "es" }) {
			jdbc.sql("UPDATE message_template SET approval_status = 'APPROVED', status_event_at = NULL").update();
			webhook(templateEvent("message_template_status_update", 1000, "{\"event\":\"PAUSED\",\"message_template_name\":\"cita_recordatorio_confirmacion\","
					+ "\"message_template_language\":\"" + language + "\",\"reason\":\"NONE\"}")).andExpect(status().isOk());
			assertThat(templateColumn("cita_recordatorio_confirmacion", "approval_status")).as(language).isEqualTo("PAUSED");
		}
		// a template that does not exist is ignored without error
		webhook(templateEvent("message_template_status_update", 1000, "{\"event\":\"PAUSED\",\"message_template_name\":\"no_existe\","
				+ "\"message_template_language\":\"es\"}")).andExpect(status().isOk());
	}

	@Test
	void duplicatedAndOutOfOrderTemplateStatusEventsNeverGoBackwards() throws Exception {
		String paused = "{\"event\":\"PAUSED\",\"message_template_name\":\"cita_cancelada\",\"message_template_language\":\"es\",\"reason\":\"NONE\"}";
		String approved = "{\"event\":\"APPROVED\",\"message_template_name\":\"cita_cancelada\",\"message_template_language\":\"es\",\"reason\":\"NONE\"}";
		webhook(templateEvent("message_template_status_update", 2000, paused)).andExpect(status().isOk());
		webhook(templateEvent("message_template_status_update", 2000, paused)).andExpect(status().isOk());
		assertThat(templateColumn("cita_cancelada", "approval_status")).isEqualTo("PAUSED");
		// an older approval that arrives late must not reopen a paused template
		webhook(templateEvent("message_template_status_update", 1000, approved)).andExpect(status().isOk());
		assertThat(templateColumn("cita_cancelada", "approval_status")).isEqualTo("PAUSED");
		webhook(templateEvent("message_template_status_update", 3000, approved)).andExpect(status().isOk());
		assertThat(templateColumn("cita_cancelada", "approval_status")).isEqualTo("APPROVED");
	}

	@Test
	void templateEventsWhoseEffectIsNotDocumentedChangeNothing() throws Exception {
		for (String event : new String[] { "ARCHIVED", "UNARCHIVED", "LOCKED", "FLAGGED", "LIMIT_EXCEEDED", "SOMETHING_NEW" }) {
			webhook(templateEvent("message_template_status_update", 5000, "{\"event\":\"" + event + "\",\"message_template_name\":\"cita_confirmacion\","
					+ "\"message_template_language\":\"es\",\"reason\":\"NONE\"}")).andExpect(status().isOk());
			assertThat(templateColumn("cita_confirmacion", "approval_status")).as(event).isEqualTo("APPROVED");
		}
	}

	@Test
	void aCategoryNoticeWaitsAndAFinishedChangeUpdatesTheCategoryOnlyIfNewer() throws Exception {
		String notice = "{\"message_template_name\":\"cita_confirmacion\",\"message_template_language\":\"es\","
				+ "\"correct_category\":\"MARKETING\",\"new_category\":\"MARKETING\",\"category_update_timestamp\":1893542400}";
		String done = "{\"message_template_name\":\"cita_confirmacion\",\"message_template_language\":\"es\","
				+ "\"previous_category\":\"UTILITY\",\"new_category\":\"MARKETING\"}";
		webhook(templateEvent("template_category_update", 1000, notice)).andExpect(status().isOk());
		assertThat(templateColumn("cita_confirmacion", "category")).isEqualTo("UTILITY");
		webhook(templateEvent("template_category_update", 2000, done)).andExpect(status().isOk());
		webhook(templateEvent("template_category_update", 2000, done)).andExpect(status().isOk());
		assertThat(templateColumn("cita_confirmacion", "category")).isEqualTo("MARKETING");
		// an older opposite change that arrives late is ignored, and an unknown category is never stored
		webhook(templateEvent("template_category_update", 1500, done.replace("MARKETING", "UTILITY").replace("\"previous_category\":\"UTILITY\"", "\"previous_category\":\"MARKETING\"")))
				.andExpect(status().isOk());
		assertThat(templateColumn("cita_confirmacion", "category")).isEqualTo("MARKETING");
		webhook(templateEvent("template_category_update", 3000, done.replace("\"new_category\":\"MARKETING\"", "\"new_category\":\"OTHER\"")))
				.andExpect(status().isOk());
		assertThat(templateColumn("cita_confirmacion", "category")).isEqualTo("MARKETING");
	}

	@Test
	void qualityEventsUpdateTheScoreInOrderAndAreShownByTheApi() throws Exception {
		String red = "{\"message_template_name\":\"cita_recordatorio_confirmacion\",\"message_template_language\":\"es\",\"previous_quality_score\":\"GREEN\",\"new_quality_score\":\"RED\"}";
		String green = red.replace("\"new_quality_score\":\"RED\"", "\"new_quality_score\":\"GREEN\"");
		webhook(templateEvent("message_template_quality_update", 2000, red)).andExpect(status().isOk());
		webhook(templateEvent("message_template_quality_update", 1000, green)).andExpect(status().isOk());
		assertThat(templateColumn("cita_recordatorio_confirmacion", "quality_score")).isEqualTo("RED");
		webhook(templateEvent("message_template_quality_update", 3000, red.replace("RED", "PURPLE"))).andExpect(status().isOk());
		assertThat(templateColumn("cita_recordatorio_confirmacion", "quality_score")).isEqualTo("RED");
		JsonNode templates = body(admin().get("/api/messaging/templates"));
		boolean found = false;
		for (JsonNode t : templates) {
			if ("cita_recordatorio_confirmacion".equals(t.get("metaName").asString())) {
				assertThat(t.get("qualityScore").asString()).isEqualTo("RED");
				found = true;
			}
		}
		assertThat(found).isTrue();
	}

	@Test
	void templateEventsNeverTouchMessageStatuses() throws Exception {
		String appointment = sentMessage("wamid.SAFE");
		webhook(templateEvent("message_template_status_update", 9000, "{\"event\":\"DISABLED\",\"message_template_name\":\"cita_confirmacion\","
				+ "\"message_template_language\":\"es\",\"reason\":\"NONE\"}")).andExpect(status().isOk());
		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("SENT");
	}

	@Test
	void aStopReplyWithoutPhoneIsMatchedThroughTheContactAndOtherwiseChangesNothing() throws Exception {
		ApiClient assistant = assistant();
		String phone = "322 555 " + ThreadLocalRandom.current().nextInt(1000, 9999);
		String patient = createPatient(assistant, "Usuario", phone);
		optIn(assistant, patient);
		String wa = "57" + phone.replace(" ", "");
		// no "from": identified by from_user_id through the contact whose wa_id is a phone number
		webhook(inboundWithoutFrom("CO.123", "BAJA", "[{\"wa_id\":\"" + wa + "\",\"user_id\":\"CO.123\"}]")).andExpect(status().isOk());
		assertThat(optOutCount(patient)).isEqualTo(1L);

		String other = createPatient(assistant, "Otro", "323 555 " + ThreadLocalRandom.current().nextInt(1000, 9999));
		optIn(assistant, other);
		// contact without a phone (a business-scoped id), a different user id, or no contact: nothing can be matched
		webhook(inboundWithoutFrom("CO.456", "BAJA", "[{\"wa_id\":\"CO.456\",\"user_id\":\"CO.456\"}]")).andExpect(status().isOk());
		webhook(inboundWithoutFrom("CO.789", "BAJA", "[{\"wa_id\":\"" + wa + "\",\"user_id\":\"CO.OTHER\"}]")).andExpect(status().isOk());
		webhook(inboundWithoutFrom("CO.789", "BAJA", "[]")).andExpect(status().isOk());
		assertThat(optOutCount(other)).isZero();
	}

	@Test
	void syncingFollowsThePagesMetaAnnouncesAndStopsOnARepeatedCursor() throws Exception {
		jdbc.sql("UPDATE message_template SET approval_status = 'DRAFT'").update();
		META.respond(c -> c.path().contains("after=CUR1")
				? Reply.json(200, "{\"data\":[{\"name\":\"cita_cancelada\",\"language\":\"es\",\"status\":\"APPROVED\",\"category\":\"MARKETING\"}],"
						+ "\"paging\":{\"cursors\":{\"before\":\"B2\",\"after\":\"CUR2\"}}}")
				: Reply.json(200, "{\"data\":[{\"name\":\"cita_confirmacion\",\"language\":\"es\",\"status\":\"APPROVED\",\"category\":\"UTILITY\"}],"
						+ "\"paging\":{\"cursors\":{\"before\":\"B1\",\"after\":\"CUR1\"},\"next\":\"https://example.invalid/next\"}}"));
		JsonNode result = body(admin().post("/api/messaging/templates/sync", "{}").andExpect(status().isOk()));
		assertThat(result.get("updated").asInt()).isEqualTo(2);
		assertThat(META.calls()).hasSize(2);
		assertThat(META.calls().get(1).path()).contains("after=CUR1");
		assertThat(templateColumn("cita_cancelada", "approval_status")).isEqualTo("APPROVED");
		assertThat(templateColumn("cita_cancelada", "category")).isEqualTo("MARKETING");

		// a server that keeps announcing the same cursor cannot make the sync loop
		META.reset();
		META.respond(c -> Reply.json(200, "{\"data\":[],\"paging\":{\"cursors\":{\"after\":\"SAME\"},\"next\":\"https://example.invalid/n\"}}"));
		admin().post("/api/messaging/templates/sync", "{}").andExpect(status().isOk());
		assertThat(META.calls()).hasSize(2);
	}

	@Test
	void aManualSyncOutranksAnEarlierWebhookEvent() throws Exception {
		webhook(templateEvent("message_template_status_update", 100, "{\"event\":\"PAUSED\",\"message_template_name\":\"cita_confirmacion\","
				+ "\"message_template_language\":\"es\",\"reason\":\"NONE\"}")).andExpect(status().isOk());
		META.respond(c -> Reply.json(200, "{\"data\":[{\"name\":\"cita_confirmacion\",\"language\":\"es_CO\",\"status\":\"APPROVED\",\"category\":\"UTILITY\"}]}"));
		admin().post("/api/messaging/templates/sync", "{}").andExpect(status().isOk());
		assertThat(templateColumn("cita_confirmacion", "approval_status")).isEqualTo("APPROVED");
		// a delayed event from before the sync cannot undo it
		webhook(templateEvent("message_template_status_update", 200, "{\"event\":\"PAUSED\",\"message_template_name\":\"cita_confirmacion\","
				+ "\"message_template_language\":\"es\",\"reason\":\"NONE\"}")).andExpect(status().isOk());
		assertThat(templateColumn("cita_confirmacion", "approval_status")).isEqualTo("APPROVED");
	}

	// ---- connection ------------------------------------------------------------------------------------

	@Test
	void validatingTheConnectionIsReadOnlyAndNeverEnablesSending() throws Exception {
		META.respond(c -> Reply.json(200, "{\"display_phone_number\":\"+57 300 123 4567\",\"verified_name\":\"Consultorio Prueba\","
				+ "\"quality_rating\":\"GREEN\",\"code_verification_status\":\"VERIFIED\",\"id\":\"111222333\"}"));
		ApiClient admin = admin();
		JsonNode before = body(admin.get("/api/messaging/connection"));
		assertThat(before.get("readiness").asString()).isEqualTo("CONFIGURED_DISABLED");

		JsonNode view = body(admin.post("/api/messaging/connection/validate", "{}").andExpect(status().isOk()));

		assertThat(view.get("status").asString()).isEqualTo("CONNECTED");
		assertThat(view.get("readiness").asString()).isEqualTo("CONNECTION_VALIDATED");
		assertThat(view.get("displayPhone").asString()).endsWith("4567").startsWith("*");
		assertThat(view.get("qualityRating").asString()).isEqualTo("GREEN");
		assertThat(META.calls()).hasSize(1);
		assertThat(META.calls().get(0).method()).isEqualTo("GET");
		assertThat(jdbc.sql("SELECT notifications_enabled FROM messaging_setting").query(Boolean.class).single()).isFalse();
		String text = view.toString();
		assertThat(text).doesNotContain(TOKEN).doesNotContain(APP_SECRET).doesNotContain(VERIFY);
		enable("DELIVER");
		assertThat(body(admin.get("/api/messaging/connection")).get("readiness").asString()).isEqualTo("REAL_SEND_ENABLED");
	}

	@Test
	void aFailedValidationLeavesTheStatusInErrorWithoutLeakingTheToken() throws Exception {
		META.respond(c -> Reply.json(401, "{\"error\":{\"code\":190,\"message\":\"token " + TOKEN + "\"}}"));
		JsonNode view = body(admin().post("/api/messaging/connection/validate", "{}").andExpect(status().isOk()));
		assertThat(view.get("status").asString()).isEqualTo("ERROR");
		assertThat(view.get("lastCheckError").asString()).isEqualTo("AUTH_INVALID");
		assertThat(view.toString()).doesNotContain(TOKEN);
	}

	@Test
	void syncingTemplatesStoresTheStatusMetaReports() throws Exception {
		jdbc.sql("UPDATE message_template SET approval_status = 'DRAFT'").update();
		META.respond(c -> Reply.json(200, "{\"data\":[{\"name\":\"cita_confirmacion\",\"language\":\"es\",\"status\":\"APPROVED\",\"category\":\"UTILITY\"},"
				+ "{\"name\":\"cita_recordatorio_confirmacion\",\"language\":\"es\",\"status\":\"REJECTED\",\"category\":\"UTILITY\"},"
				+ "{\"name\":\"otra_cosa\",\"language\":\"es\",\"status\":\"APPROVED\",\"category\":\"UTILITY\"}]}"));
		JsonNode result = body(admin().post("/api/messaging/templates/sync", "{}").andExpect(status().isOk()));
		assertThat(result.get("updated").asInt()).isEqualTo(2);
		assertThat(jdbc.sql("SELECT approval_status FROM message_template WHERE meta_name = 'cita_recordatorio_confirmacion'").query(String.class).single())
				.isEqualTo("REJECTED");
		assertThat(META.calls().get(0).path()).startsWith("/v24.0/444555666/message_templates");
	}

	@Test
	void onlyAnAdministratorWithConfigPermissionCanValidateOrSync() throws Exception {
		assistant().post("/api/messaging/connection/validate", "{}").andExpect(status().isForbidden());
		assistant().post("/api/messaging/templates/sync", "{}").andExpect(status().isForbidden());
	}

	// ---- helpers ---------------------------------------------------------------------------------------

	/** Queues and sends one message through the mock and returns its appointment id. */
	private String sentMessage(String wamid) throws Exception {
		META.respond(c -> Reply.json(200, "{\"messages\":[{\"id\":\"" + wamid + "\"}]}"));
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		dispatcher.processDue();
		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("SENT");
		return appointment;
	}

	private org.springframework.test.web.servlet.ResultActions webhook(String payload) throws Exception {
		return mvc.perform(post("/api/public/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(payload)
				.header("X-Hub-Signature-256", sign(payload)));
	}

	private static String sign(String payload) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(APP_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
	}

	private static String statusPayload(String wamid, String status, String correlation, Integer errorCode) {
		return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":\"messages\",\"value\":{"
				+ "\"messaging_product\":\"whatsapp\",\"metadata\":{\"phone_number_id\":\"111222333\"},\"statuses\":[{\"id\":\"" + wamid
				+ "\",\"status\":\"" + status + "\",\"timestamp\":\"1893456000\",\"recipient_id\":\"573000000000\""
				+ (correlation == null ? "" : ",\"biz_opaque_callback_data\":\"" + correlation + "\"")
				+ (errorCode == null ? "" : ",\"errors\":[{\"code\":" + errorCode + ",\"title\":\"x\"}]") + "}]}}]}]}";
	}

	private String templateColumn(String metaName, String column) {
		return jdbc.sql("SELECT " + column + " FROM message_template WHERE meta_name = :n").param("n", metaName).query(String.class).single();
	}

	private long optOutCount(String patient) {
		return jdbc.sql("SELECT count(*) FROM communication_preference WHERE patient_id = :p AND status = 'OPT_OUT'")
				.param("p", UUID.fromString(patient)).query(Long.class).single();
	}

	/** A template notification: its own field, with the WABA id and event time at the entry level and no message data. */
	private static String templateEvent(String field, long time, String value) {
		return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"444555666\",\"time\":" + time + ",\"changes\":[{\"field\":\""
				+ field + "\",\"value\":" + value + "}]}]}";
	}

	private static String inboundWithoutFrom(String userId, String text, String contacts) {
		return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":\"messages\",\"value\":{"
				+ "\"messaging_product\":\"whatsapp\",\"metadata\":{\"phone_number_id\":\"111222333\"},\"contacts\":" + contacts
				+ ",\"messages\":[{\"from_user_id\":\"" + userId + "\",\"id\":\"wamid.IN" + UUID.randomUUID()
				+ "\",\"timestamp\":\"1893456000\",\"type\":\"text\",\"text\":{\"body\":\"" + text + "\"}}]}}]}]}";
	}

	private static String inboundPayload(String from, String text) {
		return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":\"messages\",\"value\":{"
				+ "\"messaging_product\":\"whatsapp\",\"metadata\":{\"phone_number_id\":\"111222333\"},\"messages\":[{\"from\":\"" + from
				+ "\",\"id\":\"wamid.IN" + UUID.randomUUID() + "\",\"timestamp\":\"1893456000\",\"type\":\"text\",\"text\":{\"body\":\"" + text
				+ "\"}}]}}]}]}";
	}
}
