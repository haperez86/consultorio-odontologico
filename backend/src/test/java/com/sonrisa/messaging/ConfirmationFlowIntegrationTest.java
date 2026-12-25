package com.sonrisa.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;

import com.sonrisa.agenda.application.ReminderService;
import com.sonrisa.messaging.MetaMockServer.Reply;
import com.sonrisa.messaging.application.ConfirmationScheduler;
import com.sonrisa.support.ApiClient;

/**
 * Confirmation of appointments by WhatsApp buttons, end to end against a local mock of the Graph API: real HTTP, real database,
 * synthetic patients, no real credentials and no real message. The answer must change the confirmation request and NOTHING else.
 */
class ConfirmationFlowIntegrationTest extends MessagingTestSupport {

	private static final String APP_SECRET = "synthetic-app-secret";
	private static final String TOKEN = "SYNTHETIC-ACCESS-TOKEN-DO-NOT-USE";
	private static final String PATIENT_FROM = "573000000000";
	private static final MetaMockServer META = new MetaMockServer();

	@Autowired
	private ConfirmationScheduler scheduler;
	@Autowired
	private ReminderService legacyReminders;

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("sonrisa.messaging.whatsapp.real-send-enabled", () -> "true");
		r.add("sonrisa.messaging.whatsapp.graph-base-url", META::baseUrl);
		r.add("sonrisa.messaging.whatsapp.access-token", () -> TOKEN);
		r.add("sonrisa.messaging.whatsapp.phone-number-id", () -> "111222333");
		r.add("sonrisa.messaging.whatsapp.waba-id", () -> "444555666");
		r.add("sonrisa.messaging.whatsapp.app-secret", () -> APP_SECRET);
		r.add("sonrisa.messaging.whatsapp.webhook-verify-token", () -> "synthetic-verify-token");
		r.add("sonrisa.messaging.whatsapp.allowed-recipients", () -> "+57 300 000 0000");
		r.add("sonrisa.messaging.whatsapp.request-timeout", () -> "PT1S");
	}

	@AfterAll
	static void stopMock() {
		META.stop();
	}

	@org.springframework.beans.factory.annotation.Autowired
	private org.springframework.transaction.PlatformTransactionManager transactions;
	@org.springframework.beans.factory.annotation.Autowired
	private com.sonrisa.messaging.application.WhatsAppWebhookService webhooks;

	@BeforeEach
	void useMeta() {
		META.reset();
		jdbc.sql("UPDATE whatsapp_connection SET provider = 'WHATSAPP_CLOUD', status = 'PENDING'").update();
		jdbc.sql("UPDATE message_template SET approval_status = 'APPROVED', status_reason = NULL").update();
	}

	@AfterEach
	void restoreTemplates() {
		jdbc.sql("UPDATE message_template SET approval_status = 'DRAFT', status_reason = NULL, status_synced_at = NULL").update();
	}

	// ---- helpers --------------------------------------------------------------------------------------

	/** A request that was queued and sent through the mock: everything a reply needs to be built. */
	private record Flow(String appointmentId, UUID confirmationId, String token, String wamid, Instant startsAt, Instant now) {
	}

	private void remindersOn(int leadMinutes) {
		jdbc.sql("UPDATE messaging_setting SET notifications_enabled = true, reminders_enabled = true, reminder_lead_minutes = :l")
				.param("l", leadMinutes).update();
	}

	private Flow requested() throws Exception {
		ApiClient assistant = assistant();
		return requestedFor(assistant, optedInPatient(assistant));
	}

	private Flow requestedFor(ApiClient assistant, String patient) throws Exception {
		Instant startsAt = futureSlot();
		String appointment = createAppointment(assistant, patient, startsAt);
		Instant now = startsAt.minus(Duration.ofHours(1));
		remindersOn(1440);
		scheduler.run(now);
		dispatcher.processDue(now);
		UUID confirmation = confirmationOf(appointment);
		return new Flow(appointment, confirmation, scalar("SELECT token FROM appointment_confirmation WHERE id = :c", confirmation),
				scalar("SELECT provider_message_id FROM message_outbox WHERE confirmation_id = :c ORDER BY seq LIMIT 1", confirmation),
				startsAt, now);
	}

	/** Several appointments of the same patient planned and sent by one run, so none of them is swept as unanswered by a later one. */
	private java.util.List<Flow> requestedTogether(int count) throws Exception {
		ApiClient assistant = assistant();
		String patient = optedInPatient(assistant);
		java.util.List<Instant> starts = new java.util.ArrayList<>();
		java.util.List<String> appointments = new java.util.ArrayList<>();
		for (int i = 0; i < count; i++) {
			starts.add(futureSlot());
			appointments.add(createAppointment(assistant, patient, starts.get(i)));
		}
		Instant now = starts.get(0).minus(Duration.ofHours(1));
		remindersOn(1440);
		scheduler.run(now);
		dispatcher.processDue(now);
		java.util.List<Flow> flows = new java.util.ArrayList<>();
		for (int i = 0; i < count; i++) {
			UUID confirmation = confirmationOf(appointments.get(i));
			flows.add(new Flow(appointments.get(i), confirmation,
					scalar("SELECT token FROM appointment_confirmation WHERE id = :c", confirmation),
					scalar("SELECT provider_message_id FROM message_outbox WHERE confirmation_id = :c ORDER BY seq LIMIT 1", confirmation),
					starts.get(i), now));
		}
		return flows;
	}

	private UUID confirmationOf(String appointment) {
		return jdbc.sql("SELECT id FROM appointment_confirmation WHERE appointment_id = :a ORDER BY requested_at DESC LIMIT 1")
				.param("a", UUID.fromString(appointment)).query(UUID.class).single();
	}

	private String scalar(String sql, UUID id) {
		return jdbc.sql(sql).param("c", id).query(String.class).optional().orElse(null);
	}

	private String statusOf(Flow f) {
		return scalar("SELECT status FROM appointment_confirmation WHERE id = :c", f.confirmationId());
	}

	private String appointmentStatus(Flow f) {
		return jdbc.sql("SELECT status FROM appointment WHERE id = :a").param("a", UUID.fromString(f.appointmentId()))
				.query(String.class).single();
	}

	private long audits(String type, String reason, UUID confirmation) {
		return jdbc.sql("""
				SELECT count(*) FROM audit_event WHERE event_type = :t AND details->>'confirmationId' = :c
				  AND (CAST(:r AS varchar) IS NULL OR details->>'reason' = :r)""")
				.param("t", type).param("c", confirmation.toString()).param("r", reason).query(Long.class).single();
	}

	private long rejections(String reason) {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'CONFIRMATION_REPLY_REJECTED' AND details->>'reason' = :r")
				.param("r", reason).query(Long.class).single();
	}

	private ResultActions webhook(String payload) throws Exception {
		return mvc.perform(post("/api/public/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(payload)
				.header("X-Hub-Signature-256", sign(payload)));
	}

	private static String sign(String payload) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(APP_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
	}

	/** The webhook Meta sends when the patient taps a quick-reply button (messages[].type = "button"). */
	private static String buttonReply(String from, String contextWamid, String payload, String replyId) {
		return buttonReply(from, contextWamid, payload, payload.startsWith("REJECT") ? "Rechazar cita" : "Confirmar cita", replyId);
	}

	private static String buttonReply(String from, String contextWamid, String payload, String label, String replyId) {
		return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":\"messages\",\"value\":{"
				+ "\"messaging_product\":\"whatsapp\",\"metadata\":{\"phone_number_id\":\"111222333\"},\"messages\":[{"
				+ (contextWamid == null ? "" : "\"context\":{\"from\":\"15550783881\",\"id\":\"" + contextWamid + "\"},")
				+ (from == null ? "" : "\"from\":\"" + from + "\",") + "\"id\":\"" + replyId
				+ "\",\"timestamp\":\"1893456000\",\"type\":\"button\",\"button\":{\"payload\":\"" + payload
				+ "\",\"text\":\"" + label + "\"}}]}}]}]}";
	}

	private static String replyId() {
		return "wamid.IN" + UUID.randomUUID();
	}

	private ResultActions tap(Flow f, String action) throws Exception {
		return webhook(buttonReply(PATIENT_FROM, f.wamid(), action + ":" + f.token(), replyId())).andExpect(status().isOk());
	}

	// ---- sending the request --------------------------------------------------------------------------

	@Test
	void theReminderGoesOutWithTheTwoButtonsAndOpensAPendingRequestWithoutTouchingTheAppointment() throws Exception {
		Flow f = requested();

		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
		assertThat(appointmentStatus(f)).isEqualTo("PROGRAMADA");
		assertThat(f.wamid()).startsWith("wamid.TEST");
		JsonNode sent = json.readTree(META.calls().get(META.calls().size() - 1).body());
		assertThat(sent.get("template").get("name").asString()).isEqualTo("cita_recordatorio_confirmacion");
		JsonNode components = sent.get("template").get("components");
		assertThat(components.get(0).get("type").asString()).isEqualTo("body");
		assertThat(components.get(0).get("parameters")).hasSize(4);
		JsonNode confirm = components.get(1);
		assertThat(confirm.get("type").asString()).isEqualTo("button");
		assertThat(confirm.get("sub_type").asString()).isEqualTo("quick_reply");
		assertThat(confirm.get("index").asString()).isEqualTo("0");
		assertThat(confirm.get("parameters").get(0).get("payload").asString()).isEqualTo("CONFIRM:" + f.token());
		JsonNode reject = components.get(2);
		assertThat(reject.get("index").asString()).isEqualTo("1");
		assertThat(reject.get("parameters").get(0).get("payload").asString()).isEqualTo("REJECT:" + f.token());
		assertThat(audits("CONFIRMATION_REQUESTED", null, f.confirmationId())).isEqualTo(1L);
	}

	@Test
	void theAgendaShowsTheRequestWithoutExposingTheToken() throws Exception {
		Flow f = requested();
		tap(f, "CONFIRM");

		JsonNode appointment = body(assistant().get("/api/appointments/" + f.appointmentId()).andExpect(status().isOk()));

		assertThat(appointment.get("status").asString()).isEqualTo("PROGRAMADA");
		JsonNode confirmation = appointment.get("confirmation");
		assertThat(confirmation.get("status").asString()).isEqualTo("CONFIRMADA");
		assertThat(confirmation.get("respondedAt").asString()).isNotBlank();
		assertThat(confirmation.get("messageCount").asInt()).isEqualTo(1);
		assertThat(confirmation.get("lastMessageStatus").asString()).isEqualTo("SENT");
		assertThat(confirmation.has("token")).isFalse();
		assertThat(appointment.toString()).doesNotContain(f.token());
	}

	// ---- valid answers --------------------------------------------------------------------------------

	@Test
	void confirmingRecordsTheAnswerAndLeavesTheAppointmentUntouched() throws Exception {
		Flow f = requested();

		tap(f, "CONFIRM");

		assertThat(statusOf(f)).isEqualTo("CONFIRMADA");
		assertThat(scalar("SELECT response_message_id FROM appointment_confirmation WHERE id = :c", f.confirmationId())).startsWith("wamid.IN");
		assertThat(scalar("SELECT responded_at::text FROM appointment_confirmation WHERE id = :c", f.confirmationId())).isNotBlank();
		assertThat(appointmentStatus(f)).isEqualTo("PROGRAMADA");
		assertThat(audits("CONFIRMATION_ANSWERED", null, f.confirmationId())).isEqualTo(1L);
	}

	@Test
	void rejectingRecordsTheRefusalAndNeitherCancelsNorChangesTheAppointment() throws Exception {
		Flow f = requested();

		tap(f, "REJECT");

		assertThat(statusOf(f)).isEqualTo("RECHAZADA");
		assertThat(appointmentStatus(f)).isEqualTo("PROGRAMADA");
		assertThat(scalar("SELECT cancelled_at::text FROM appointment WHERE id = :c", UUID.fromString(f.appointmentId()))).isNull();
	}

	@Test
	void aReplayedEventAndASecondDifferentTapChangeNothing() throws Exception {
		Flow f = requested();
		String replay = buttonReply(PATIENT_FROM, f.wamid(), "CONFIRM:" + f.token(), replyId());

		webhook(replay).andExpect(status().isOk());
		webhook(replay).andExpect(status().isOk());
		tap(f, "REJECT");

		assertThat(statusOf(f)).isEqualTo("CONFIRMADA");
		assertThat(audits("CONFIRMATION_ANSWERED", null, f.confirmationId())).isEqualTo(1L);
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "DUPLICATE_EVENT", f.confirmationId())).isZero(); // no token lookup yet: global
		assertThat(rejections("DUPLICATE_EVENT")).isGreaterThanOrEqualTo(1L);
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "ALREADY_ANSWERED", f.confirmationId())).isEqualTo(1L);
	}

	@Test
	void twoAnswersAtTheSameTimeHaveExactlyOneWinner() throws Exception {
		Flow f = requested();
		ExecutorService pool = Executors.newFixedThreadPool(2);
		CountDownLatch go = new CountDownLatch(1);
		try {
			Callable<Integer> confirm = () -> {
				go.await();
				return webhook(buttonReply(PATIENT_FROM, f.wamid(), "CONFIRM:" + f.token(), replyId())).andReturn().getResponse().getStatus();
			};
			Callable<Integer> reject = () -> {
				go.await();
				return webhook(buttonReply(PATIENT_FROM, f.wamid(), "REJECT:" + f.token(), replyId())).andReturn().getResponse().getStatus();
			};
			Future<Integer> a = pool.submit(confirm);
			Future<Integer> b = pool.submit(reject);
			go.countDown();
			assertThat(a.get()).isEqualTo(200);
			assertThat(b.get()).isEqualTo(200);
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(statusOf(f)).isIn("CONFIRMADA", "RECHAZADA");
		assertThat(audits("CONFIRMATION_ANSWERED", null, f.confirmationId())).isEqualTo(1L);
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "ALREADY_ANSWERED", f.confirmationId())).isEqualTo(1L);
	}

	// ---- refused answers ------------------------------------------------------------------------------

	@Test
	void anUnknownTokenIsRefusedAndAuditedWithoutChangingAnything() throws Exception {
		Flow f = requested();
		long before = rejections("UNKNOWN_TOKEN");

		webhook(buttonReply(PATIENT_FROM, f.wamid(), "CONFIRM:" + "A".repeat(43), replyId())).andExpect(status().isOk());

		assertThat(rejections("UNKNOWN_TOKEN")).isEqualTo(before + 1);
		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
	}

	@Test
	void aButtonOfAnotherTemplateIsNotAConfirmationAnswer() throws Exception {
		Flow f = requested();
		long before = rejections("UNKNOWN_TOKEN");

		webhook(buttonReply(PATIENT_FROM, f.wamid(), "opt-out", replyId())).andExpect(status().isOk());

		assertThat(rejections("UNKNOWN_TOKEN")).isEqualTo(before);
		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
	}

	@Test
	void aReplyWhoseContextIsNotAMessageOfTheRequestIsRefused() throws Exception {
		Flow f = requested();

		webhook(buttonReply(PATIENT_FROM, "wamid.SOMETHING-ELSE", "CONFIRM:" + f.token(), replyId())).andExpect(status().isOk());
		webhook(buttonReply(PATIENT_FROM, null, "CONFIRM:" + f.token(), replyId())).andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "CONTEXT_MISMATCH", f.confirmationId())).isEqualTo(2L);
	}

	@Test
	void aReplyFromAnotherPhoneOrWithoutAPhoneIsRefused() throws Exception {
		Flow f = requested();

		webhook(buttonReply("573009998877", f.wamid(), "CONFIRM:" + f.token(), replyId())).andExpect(status().isOk());
		webhook(buttonReply(null, f.wamid(), "CONFIRM:" + f.token(), replyId())).andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "PHONE_MISMATCH", f.confirmationId())).isEqualTo(1L);
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "PHONE_UNVERIFIABLE", f.confirmationId())).isEqualTo(1L);
	}

	@Test
	void theTokenOfAnotherAppointmentNeverChangesThisOne() throws Exception {
		java.util.List<Flow> both = requestedTogether(2);
		Flow a = both.get(0);
		Flow b = both.get(1);

		// The reply is to A's message but carries B's token, and the other way round.
		webhook(buttonReply(PATIENT_FROM, a.wamid(), "CONFIRM:" + b.token(), replyId())).andExpect(status().isOk());
		webhook(buttonReply(PATIENT_FROM, b.wamid(), "REJECT:" + a.token(), replyId())).andExpect(status().isOk());

		assertThat(statusOf(a)).isEqualTo("PENDIENTE");
		assertThat(statusOf(b)).isEqualTo("PENDIENTE");
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "CONTEXT_MISMATCH", b.confirmationId())).isEqualTo(1L);
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "CONTEXT_MISMATCH", a.confirmationId())).isEqualTo(1L);
	}

	@Test
	void anAnswerAfterTheDeadlineExpiresTheRequestAndIsRefused() throws Exception {
		Flow f = requested();
		jdbc.sql("UPDATE appointment_confirmation SET requested_at = TIMESTAMPTZ '2020-01-01', expires_at = TIMESTAMPTZ '2020-01-02' WHERE id = :c")
				.param("c", f.confirmationId()).update();

		tap(f, "CONFIRM");

		assertThat(statusOf(f)).isEqualTo("VENCIDA");
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "EXPIRED", f.confirmationId())).isEqualTo(1L);
		assertThat(audits("CONFIRMATION_EXPIRED", null, f.confirmationId())).isEqualTo(1L);
		assertThat(appointmentStatus(f)).isEqualTo("PROGRAMADA");
		tap(f, "CONFIRM");
		assertThat(statusOf(f)).isEqualTo("VENCIDA");
	}

	@Test
	void whenTheClinicKeepsUnansweredRequestsOpenALateAnswerIsStillAcceptedBeforeTheAppointment() throws Exception {
		Flow f = requested();
		jdbc.sql("UPDATE messaging_setting SET no_response_action = 'KEEP_PENDING'").update();
		jdbc.sql("UPDATE appointment_confirmation SET requested_at = TIMESTAMPTZ '2020-01-01', expires_at = TIMESTAMPTZ '2020-01-02' WHERE id = :c")
				.param("c", f.confirmationId()).update();

		scheduler.run(f.now());
		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
		JsonNode shown = body(assistant().get("/api/appointments/" + f.appointmentId()).andExpect(status().isOk())).get("confirmation");
		assertThat(shown.get("overdue").asBoolean()).isTrue();
		tap(f, "CONFIRM");

		assertThat(statusOf(f)).isEqualTo("CONFIRMADA");
	}

	@Test
	void aCancelledOrRescheduledOrMovedAppointmentRefusesTheAnswer() throws Exception {
		java.util.List<Flow> three = requestedTogether(3);
		Flow cancelled = three.get(0);
		Flow rescheduled = three.get(1);
		Flow moved = three.get(2);
		jdbc.sql("UPDATE appointment SET status = 'CANCELADA' WHERE id = :a").param("a", UUID.fromString(cancelled.appointmentId())).update();
		jdbc.sql("UPDATE appointment SET status = 'REPROGRAMADA' WHERE id = :a").param("a", UUID.fromString(rescheduled.appointmentId())).update();
		// one hour later still fits in the gap between test slots, so it cannot collide with another test's appointment
		jdbc.sql("UPDATE appointment SET starts_at = starts_at + interval '1 hour', ends_at = ends_at + interval '1 hour' WHERE id = :a")
				.param("a", UUID.fromString(moved.appointmentId())).update();

		tap(cancelled, "CONFIRM");
		tap(rescheduled, "CONFIRM");
		tap(moved, "CONFIRM");

		assertThat(statusOf(cancelled)).isEqualTo("PENDIENTE");
		assertThat(statusOf(rescheduled)).isEqualTo("PENDIENTE");
		assertThat(statusOf(moved)).isEqualTo("PENDIENTE");
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "APPOINTMENT_CANCELLED", cancelled.confirmationId())).isEqualTo(1L);
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "APPOINTMENT_RESCHEDULED", rescheduled.confirmationId())).isEqualTo(1L);
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "APPOINTMENT_CHANGED", moved.confirmationId())).isEqualTo(1L);
		assertThat(appointmentStatus(cancelled)).isEqualTo("CANCELADA");
	}

	@Test
	void cancellingThroughTheAgendaClosesTheOpenRequest() throws Exception {
		Flow f = requested();

		assistant().post("/api/appointments/" + f.appointmentId() + "/transition",
				"{\"to\":\"CANCELADA\",\"reason\":\"Prueba sintetica\"}").andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("VENCIDA");
		assertThat(scalar("SELECT status_reason FROM appointment_confirmation WHERE id = :c", f.confirmationId())).isEqualTo("CITA_CANCELADA");
		tap(f, "CONFIRM");
		assertThat(statusOf(f)).isEqualTo("VENCIDA");
	}

	// ---- requests that cannot be delivered ------------------------------------------------------------

	@Test
	void aPatientWithoutPhoneOrWithoutConsentIsSinContactoAndNothingIsSent() throws Exception {
		ApiClient assistant = assistant();
		Flow noPhone = requestedFor(assistant, createPatient(assistant, "SinTelefono", null));
		Flow noConsent = requestedFor(assistant, createPatient(assistant, "SinConsentimiento", "300 000 0000"));

		assertThat(statusOf(noPhone)).isEqualTo("SIN_CONTACTO");
		assertThat(statusOf(noConsent)).isEqualTo("SIN_CONTACTO");
		assertThat(noPhone.wamid()).isNull();
		assertThat(noConsent.wamid()).isNull();
		assertThat(META.calls()).isEmpty();
		JsonNode shown = body(assistant.get("/api/appointments/" + noConsent.appointmentId()).andExpect(status().isOk())).get("confirmation");
		assertThat(shown.get("status").asString()).isEqualTo("SIN_CONTACTO");
		assertThat(shown.get("lastMessageStatus").asString()).isEqualTo("BLOCKED");
		assertThat(audits("CONFIRMATION_NO_CONTACT", null, noPhone.confirmationId())).isEqualTo(1L);
	}

	@Test
	void aPermanentErrorFromMetaMakesTheRequestSinContactoAndAManualRetryOpensItAgain() throws Exception {
		META.respond(c -> Reply.json(401, "{\"error\":{\"message\":\"x\",\"type\":\"OAuthException\",\"code\":190}}"));
		Flow f = requested();
		assertThat(statusOf(f)).isEqualTo("SIN_CONTACTO");
		assertThat(appointmentStatus(f)).isEqualTo("PROGRAMADA");
		String message = scalar("SELECT id::text FROM message_outbox WHERE confirmation_id = :c", f.confirmationId());

		admin().post("/api/messaging/messages/" + message + "/retry", "{}").andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
		META.reset();
		dispatcher.processDue(f.now());
		assertThat(jdbc.sql("SELECT status FROM message_outbox WHERE id = CAST(:i AS uuid)").param("i", message).query(String.class).single())
				.isEqualTo("SENT");
	}

	@Test
	void aTransientErrorIsRetriedAndTheRequestStaysPendingMeanwhile() throws Exception {
		META.respond(c -> Reply.json(429, "{\"error\":{\"message\":\"slow\",\"code\":130429}}"));
		Flow f = requested();

		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
		assertThat(scalar("SELECT status FROM message_outbox WHERE confirmation_id = :c", f.confirmationId())).isEqualTo("PENDING");
		META.reset();
		dispatcher.processDue(f.now().plus(Duration.ofHours(1)));
		assertThat(scalar("SELECT status FROM message_outbox WHERE confirmation_id = :c", f.confirmationId())).isEqualTo("SENT");
		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
	}

	private static String deliveryStatus(String wamid, String status, Integer errorCode) {
		return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":\"messages\",\"value\":{"
				+ "\"messaging_product\":\"whatsapp\",\"metadata\":{\"phone_number_id\":\"111222333\"},\"statuses\":[{\"id\":\"" + wamid
				+ "\",\"status\":\"" + status + "\",\"timestamp\":\"1893456000\",\"recipient_id\":\"" + PATIENT_FROM + "\""
				+ (errorCode == null ? "" : ",\"errors\":[{\"code\":" + errorCode + ",\"title\":\"x\"}]") + "}]}}]}]}";
	}

	@Test
	void aDeliveryFailureReportedLaterByMetaMakesTheRequestSinContactoOnceAndAManualRetryOpensItAgain() throws Exception {
		Flow f = requested();
		assertThat(statusOf(f)).isEqualTo("PENDIENTE");

		webhook(deliveryStatus(f.wamid(), "failed", 131026)).andExpect(status().isOk());
		webhook(deliveryStatus(f.wamid(), "failed", 131026)).andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("SIN_CONTACTO");
		assertThat(appointmentStatus(f)).isEqualTo("PROGRAMADA");
		assertThat(audits("CONFIRMATION_NO_CONTACT", "RECIPIENT_INVALID", f.confirmationId())).isEqualTo(1L);
		JsonNode shown = body(assistant().get("/api/appointments/" + f.appointmentId()).andExpect(status().isOk())).get("confirmation");
		assertThat(shown.get("status").asString()).isEqualTo("SIN_CONTACTO");
		assertThat(shown.get("lastMessageErrorCode").asString()).isEqualTo("RECIPIENT_INVALID");

		String message = scalar("SELECT id::text FROM message_outbox WHERE confirmation_id = :c", f.confirmationId());
		admin().post("/api/messaging/messages/" + message + "/retry", "{}").andExpect(status().isOk());
		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
	}

	@Test
	void aDeliveryThatArrivesAfterTheFailureOpensTheRequestAgainAndTheAnswerIsAccepted() throws Exception {
		Flow f = requested();
		webhook(deliveryStatus(f.wamid(), "failed", 131026)).andExpect(status().isOk());

		webhook(deliveryStatus(f.wamid(), "delivered", null)).andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
		tap(f, "CONFIRM");
		assertThat(statusOf(f)).isEqualTo("CONFIRMADA");
	}

	@Test
	void aSentStatusThatArrivesAfterTheFailureDoesNotHideIt() throws Exception {
		Flow f = requested();
		webhook(deliveryStatus(f.wamid(), "failed", 131026)).andExpect(status().isOk());

		webhook(deliveryStatus(f.wamid(), "sent", null)).andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("SIN_CONTACTO");
		assertThat(scalar("SELECT status FROM message_outbox WHERE confirmation_id = :c", f.confirmationId())).isEqualTo("FAILED");
	}

	@Test
	void aRepeatedFailureOfThePreviousAttemptDoesNotCancelTheManualRetry() throws Exception {
		Flow f = requested();
		String failed = deliveryStatus(f.wamid(), "failed", 131026);
		webhook(failed).andExpect(status().isOk());
		String message = scalar("SELECT id::text FROM message_outbox WHERE confirmation_id = :c", f.confirmationId());
		admin().post("/api/messaging/messages/" + message + "/retry", "{}").andExpect(status().isOk());

		webhook(failed).andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
		dispatcher.processDue(f.now());
		assertThat(scalar("SELECT status FROM message_outbox WHERE confirmation_id = :c", f.confirmationId())).isEqualTo("SENT");
		assertThat(scalar("SELECT provider_message_id FROM message_outbox WHERE confirmation_id = :c", f.confirmationId())).isNotEqualTo(f.wamid());
	}

	@Test
	void aCertainFailureReplacesAnUncertainOutcome() throws Exception {
		Flow f = requested();
		jdbc.sql("UPDATE message_outbox SET status = 'FAILED', error_code = 'OUTCOME_UNKNOWN' WHERE confirmation_id = :c")
				.param("c", f.confirmationId()).update();

		webhook(deliveryStatus(f.wamid(), "failed", 131026)).andExpect(status().isOk());

		assertThat(scalar("SELECT error_code FROM message_outbox WHERE confirmation_id = :c", f.confirmationId())).isEqualTo("RECIPIENT_INVALID");
		assertThat(statusOf(f)).isEqualTo("SIN_CONTACTO");
	}

	/** Two reminders of one request, both sent. */
	private java.util.List<String> twoReminders(ApiClient assistant, UUID[] confirmation) throws Exception {
		jdbc.sql("UPDATE messaging_setting SET notifications_enabled = true, reminders_enabled = true, reminder_lead_minutes = 1440, "
				+ "reminder_followup_lead_minutes = 60").update();
		Instant startsAt = futureSlot();
		String appointment = createAppointment(assistant, optedInPatient(assistant), startsAt);
		for (Instant at : java.util.List.of(startsAt.minus(Duration.ofHours(20)), startsAt.minus(Duration.ofMinutes(30)))) {
			scheduler.run(at);
			dispatcher.processDue(at);
		}
		confirmation[0] = confirmationOf(appointment);
		return jdbc.sql("SELECT provider_message_id FROM message_outbox WHERE confirmation_id = :c ORDER BY seq")
				.param("c", confirmation[0]).query(String.class).list();
	}

	@Test
	void whenBothRemindersFailAtTheSameTimeTheRequestStillEndsSinContacto() throws Exception {
		UUID[] confirmation = new UUID[1];
		java.util.List<String> wamids = twoReminders(assistant(), confirmation);
		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			// The first notification is processed but not committed yet while the second one arrives.
			Future<?> second = new org.springframework.transaction.support.TransactionTemplate(transactions).execute(s -> {
				webhooks.process(deliveryStatus(wamids.get(0), "failed", 131026).getBytes(StandardCharsets.UTF_8));
				Future<?> other = pool.submit(
						() -> webhooks.process(deliveryStatus(wamids.get(1), "failed", 131026).getBytes(StandardCharsets.UTF_8)));
				try {
					other.get(1, java.util.concurrent.TimeUnit.SECONDS);
				}
				catch (java.util.concurrent.TimeoutException expected) {
					// Waiting for the first one: that is the point.
				}
				catch (Exception ex) {
					throw new IllegalStateException(ex);
				}
				return other;
			});
			second.get(10, java.util.concurrent.TimeUnit.SECONDS);
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(scalar("SELECT status FROM appointment_confirmation WHERE id = :c", confirmation[0])).isEqualTo("SIN_CONTACTO");
	}

	@Test
	void whenClosingTheRequestFailsTheReminderOfACancelledAppointmentIsStillWithdrawn() throws Exception {
		ApiClient assistant = assistant();
		Instant startsAt = futureSlot();
		String appointment = createAppointment(assistant, optedInPatient(assistant), startsAt);
		remindersOn(1440);
		scheduler.run(startsAt.minus(Duration.ofHours(1)));

		whileRefusing("appointment_confirmation", "status <> 'VENCIDA'", () -> assistant
				.post("/api/appointments/" + appointment + "/transition", "{\"to\":\"CANCELADA\",\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isOk()));

		assertThat(onlyMessage(admin(), appointment).get("status").asString()).isEqualTo("CANCELLED");
	}

	@Test
	void aLateDeliveryFailureNeverUndoesAnAnswer() throws Exception {
		Flow f = requested();
		tap(f, "CONFIRM");

		webhook(deliveryStatus(f.wamid(), "failed", 131026)).andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("CONFIRMADA");
	}

	@Test
	void theRequestIsSinContactoOnlyWhenNoneOfItsRemindersCouldBeDelivered() throws Exception {
		UUID[] holder = new UUID[1];
		java.util.List<String> wamids = twoReminders(assistant(), holder);
		UUID confirmation = holder[0];
		assertThat(wamids).hasSize(2);

		webhook(deliveryStatus(wamids.get(0), "failed", 131026)).andExpect(status().isOk());
		assertThat(scalar("SELECT status FROM appointment_confirmation WHERE id = :c", confirmation)).isEqualTo("PENDIENTE");

		webhook(deliveryStatus(wamids.get(1), "failed", 131026)).andExpect(status().isOk());
		assertThat(scalar("SELECT status FROM appointment_confirmation WHERE id = :c", confirmation)).isEqualTo("SIN_CONTACTO");
	}

	@Test
	void aButtonWhoseLabelContradictsItsPayloadIsRefusedAndAudited() throws Exception {
		// The template was approved with the buttons in the opposite order: the patient reads "Rechazar cita" and Meta returns CONFIRM.
		Flow f = requested();

		webhook(buttonReply(PATIENT_FROM, f.wamid(), "CONFIRM:" + f.token(), "Rechazar cita", replyId())).andExpect(status().isOk());
		webhook(buttonReply(PATIENT_FROM, f.wamid(), "REJECT:" + f.token(), "Confirmar cita", replyId())).andExpect(status().isOk());
		webhook(buttonReply(PATIENT_FROM, f.wamid(), "CONFIRM:" + f.token(), "", replyId())).andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("PENDIENTE");
		assertThat(audits("CONFIRMATION_REPLY_REJECTED", "BUTTON_MISMATCH", f.confirmationId())).isEqualTo(3L);
		assertThat(audits("CONFIRMATION_ANSWERED", null, f.confirmationId())).isZero();
	}

	@Test
	void theLabelIsComparedIgnoringCaseAndSurroundingSpaces() throws Exception {
		Flow f = requested();

		webhook(buttonReply(PATIENT_FROM, f.wamid(), "REJECT:" + f.token(), " RECHAZAR CITA ", replyId())).andExpect(status().isOk());

		assertThat(statusOf(f)).isEqualTo("RECHAZADA");
	}

	@Test
	void deliveryStatusesReachTheAgenda() throws Exception {
		Flow f = requested();
		String statuses = "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":[{\"field\":\"messages\",\"value\":{"
				+ "\"messaging_product\":\"whatsapp\",\"metadata\":{\"phone_number_id\":\"111222333\"},\"statuses\":[{\"id\":\"" + f.wamid()
				+ "\",\"status\":\"delivered\",\"timestamp\":\"1893456000\",\"recipient_id\":\"" + PATIENT_FROM + "\"}]}}]}]}";

		webhook(statuses).andExpect(status().isOk());

		JsonNode shown = body(assistant().get("/api/appointments/" + f.appointmentId()).andExpect(status().isOk())).get("confirmation");
		assertThat(shown.get("lastMessageStatus").asString()).isEqualTo("DELIVERED");
		assertThat(shown.get("lastDeliveredAt").asString()).isNotBlank();
	}

	// ---- scheduling -----------------------------------------------------------------------------------

	@Test
	void nothingIsPlannedUnlessEverythingIsSwitchedOnAndTheDefaultsAreOff() throws Exception {
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		Instant now = Instant.now();

		// untouched defaults
		ConfirmationScheduler.Result idle = scheduler.run(now);
		assertThat(idle.reminders() + idle.followups()).isZero();
		// reminders on but notifications off, and the other way round
		jdbc.sql("UPDATE messaging_setting SET reminders_enabled = true, reminder_lead_minutes = 99999999").update();
		assertThat(scheduler.run(now).reminders()).isZero();
		jdbc.sql("UPDATE messaging_setting SET reminders_enabled = false, notifications_enabled = true").update();
		assertThat(scheduler.run(now).reminders()).isZero();

		assertThat(outboxCount(appointment)).isZero();
		assertThat(jdbc.sql("""
				SELECT column_default FROM information_schema.columns
				WHERE table_schema = current_schema() AND table_name = 'messaging_setting' AND column_name = 'no_response_action'""").query(String.class).single())
				.contains("MARK_EXPIRED");
		assertThat(jdbc.sql("""
				SELECT is_nullable FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = 'messaging_setting'
				  AND column_name IN ('reminder_followup_lead_minutes', 'confirmation_window_minutes')""").query(String.class).list())
				.containsOnly("YES");
	}

	@Test
	void theReminderIsPlannedOnceAndTheOldSimulationStepsAside() throws Exception {
		ApiClient assistant = assistant();
		Instant startsAt = futureSlot();
		String appointment = createAppointment(assistant, optedInPatient(assistant), startsAt);
		Instant now = startsAt.minus(Duration.ofHours(1));
		remindersOn(1440);

		scheduler.run(now);
		scheduler.run(now);
		scheduler.run(now.plus(Duration.ofMinutes(5)));

		assertThat(outboxCount(appointment)).isEqualTo(1L);
		assertThat(legacyReminders.dueAppointmentIds(100)).doesNotContain(UUID.fromString(appointment));
		assistant.post("/api/appointments/" + appointment + "/reminder/simulate", "{}").andExpect(status().isConflict());
		assertThat(jdbc.sql("SELECT status FROM appointment_reminder WHERE appointment_id = :a")
				.param("a", UUID.fromString(appointment)).query(String.class).single()).isEqualTo("SCHEDULED");
		assertThat(jdbc.sql("SELECT status FROM appointment WHERE id = :a").param("a", UUID.fromString(appointment))
				.query(String.class).single()).isEqualTo("PROGRAMADA");
	}

	@Test
	void theAdditionalReminderSharesTheRequestIsQueuedOnceAndOnlyWhileItIsOpen() throws Exception {
		jdbc.sql("UPDATE messaging_setting SET notifications_enabled = true, reminders_enabled = true, reminder_lead_minutes = 1440, "
				+ "reminder_followup_lead_minutes = 60").update();
		ApiClient assistant = assistant();
		Instant startsAt = futureSlot();
		String appointment = createAppointment(assistant, optedInPatient(assistant), startsAt);
		Instant first = startsAt.minus(Duration.ofHours(20));
		Instant second = startsAt.minus(Duration.ofMinutes(30));

		scheduler.run(first);
		dispatcher.processDue(first);
		assertThat(outboxCount(appointment)).isEqualTo(1L);
		scheduler.run(second);
		scheduler.run(second);
		dispatcher.processDue(second);

		assertThat(outboxCount(appointment)).isEqualTo(2L);
		UUID confirmation = confirmationOf(appointment);
		assertThat(jdbc.sql("SELECT count(DISTINCT confirmation_id) FROM message_outbox WHERE appointment_id = :a")
				.param("a", UUID.fromString(appointment)).query(Long.class).single()).isEqualTo(1L);
		// the button of the additional message answers the same request
		String followupWamid = jdbc.sql("SELECT provider_message_id FROM message_outbox WHERE dedupe_key LIKE 'REMINDER_FOLLOWUP:%' AND appointment_id = :a")
				.param("a", UUID.fromString(appointment)).query(String.class).single();
		String token = scalar("SELECT token FROM appointment_confirmation WHERE id = :c", confirmation);
		webhook(buttonReply(PATIENT_FROM, followupWamid, "CONFIRM:" + token, replyId())).andExpect(status().isOk());
		assertThat(scalar("SELECT status FROM appointment_confirmation WHERE id = :c", confirmation)).isEqualTo("CONFIRMADA");

		// answered: nothing more is asked of the patient
		Instant third = startsAt.minus(Duration.ofMinutes(10));
		scheduler.run(third);
		assertThat(outboxCount(appointment)).isEqualTo(2L);
	}

	@Test
	void theSweepExpiresRequestsNobodyAnswered() throws Exception {
		Flow f = requested();
		jdbc.sql("UPDATE appointment_confirmation SET requested_at = TIMESTAMPTZ '2020-01-01', expires_at = TIMESTAMPTZ '2020-01-02' WHERE id = :c")
				.param("c", f.confirmationId()).update();

		scheduler.run(f.now());

		assertThat(statusOf(f)).isEqualTo("VENCIDA");
		assertThat(scalar("SELECT status_reason FROM appointment_confirmation WHERE id = :c", f.confirmationId())).isEqualTo("SIN_RESPUESTA");
		assertThat(audits("CONFIRMATION_EXPIRED", "SIN_RESPUESTA", f.confirmationId())).isEqualTo(1L);
		assertThat(appointmentStatus(f)).isEqualTo("PROGRAMADA");
	}

	@Test
	void theResponseWindowCapsTheDeadlineAndTheSettingsAreValidated() throws Exception {
		jdbc.sql("UPDATE messaging_setting SET confirmation_window_minutes = 30").update();
		Flow f = requested();

		Instant expires = Instant.parse(scalar("SELECT to_char(expires_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') FROM appointment_confirmation WHERE id = :c", f.confirmationId()));
		assertThat(expires).isEqualTo(f.now().plus(Duration.ofMinutes(30)).truncatedTo(java.time.temporal.ChronoUnit.SECONDS));

		ApiClient admin = admin();
		String base = "{\"notificationsEnabled\":false,\"notifyOnCreate\":false,\"notifyOnCancel\":false,\"notifyOnReschedule\":false,"
				+ "\"remindersEnabled\":false,\"reminderLeadMinutes\":120,\"sendWindowStart\":null,\"sendWindowEnd\":null,"
				+ "\"simulationOutcome\":\"DELIVER\",";
		admin.put("/api/messaging/settings", base + "\"reminderFollowupLeadMinutes\":120}").andExpect(status().isBadRequest());
		admin.put("/api/messaging/settings", base + "\"reminderFollowupLeadMinutes\":-5}").andExpect(status().isBadRequest());
		admin.put("/api/messaging/settings", base + "\"confirmationWindowMinutes\":0}").andExpect(status().isBadRequest());
		JsonNode saved = body(admin.put("/api/messaging/settings", base
				+ "\"reminderFollowupLeadMinutes\":30,\"confirmationWindowMinutes\":600,\"noResponseAction\":\"KEEP_PENDING\"}")
				.andExpect(status().isOk()));
		assertThat(saved.get("reminderFollowupLeadMinutes").asInt()).isEqualTo(30);
		assertThat(saved.get("confirmationWindowMinutes").asInt()).isEqualTo(600);
		assertThat(saved.get("noResponseAction").asString()).isEqualTo("KEEP_PENDING");
		// a client that does not know the new fields keeps the neutral defaults
		JsonNode legacy = body(admin.put("/api/messaging/settings", base.substring(0, base.length() - 1) + "}").andExpect(status().isOk()));
		assertThat(legacy.get("noResponseAction").asString()).isEqualTo("MARK_EXPIRED");
		assertThat(legacy.get("reminderFollowupLeadMinutes").isNull()).isTrue();
	}
}
