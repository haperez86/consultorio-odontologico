package com.sonrisa.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.databind.JsonNode;

import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.messaging.application.MessagingService;
import com.sonrisa.messaging.application.OutboxDispatcher;
import com.sonrisa.messaging.domain.MessageKind;
import com.sonrisa.support.ApiClient;

/** Outbox behaviour with the SIMULATED provider only: no real message is ever sent. */
class MessagingOutboxIntegrationTest extends MessagingTestSupport {

	@Autowired
	private MessagingService messaging;
	@Autowired
	private ClinicService clinic;

	@Test
	void everythingIsOffByDefaultAndNothingIsQueued() throws Exception {
		ApiClient admin = admin();
		JsonNode settings = body(admin.get("/api/messaging/settings").andExpect(status().isOk()));
		assertThat(settings.get("notificationsEnabled").asBoolean()).isFalse();
		assertThat(settings.get("notifyOnCreate").asBoolean()).isFalse();
		assertThat(settings.get("remindersEnabled").asBoolean()).isFalse();
		assertThat(settings.get("reminderLeadMinutes").isNull()).isTrue();
		assertThat(settings.get("sendWindowStart").isNull()).isTrue();
		JsonNode connection = body(admin.get("/api/messaging/connection").andExpect(status().isOk()));
		assertThat(connection.get("provider").asString()).isEqualTo("SIMULATED");
		assertThat(connection.get("simulation").asBoolean()).isTrue();
		assertThat(connection.get("tokenConfigured").asBoolean()).isFalse();

		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		assertThat(outboxCount(appointment)).isZero();
	}

	@Test
	void creatingAnAppointmentQueuesAMinimalNoticeLinkedToPatientAndAppointment() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String patient = optedInPatient(assistant);
		String appointment = createAppointment(assistant, patient, futureSlot());

		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("kind").asString()).isEqualTo("CREATED_NOTICE");
		assertThat(message.get("status").asString()).isEqualTo("PENDING");
		assertThat(message.get("simulated").asBoolean()).isTrue();
		assertThat(message.get("patientId").asString()).isEqualTo(patient);
		assertThat(message.get("appointmentId").asString()).isEqualTo(appointment);
		assertThat(message.get("toPhoneMasked").asString()).isEqualTo("+57 *** *** 0000");
		String text = message.get("renderedText").asString();
		assertThat(text).contains("Paciente").contains("Salud");
		assertThat(text).doesNotContain("Control de prueba").doesNotContain("300");
		// The phone number is never persisted: only the masked form exists in the table.
		String stored = jdbc.sql("SELECT to_phone_masked || rendered_text FROM message_outbox WHERE appointment_id = :a")
				.param("a", UUID.fromString(appointment)).query(String.class).single();
		assertThat(stored).doesNotContain("3000000000").doesNotContain("300 000");
	}

	@Test
	void theSameRequestIsIdempotentAndNeverDuplicatesAMessage() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String patient = optedInPatient(assistant);
		String appointment = createAppointment(assistant, patient, futureSlot());
		UUID appointmentId = UUID.fromString(appointment);
		var first = messaging.enqueue(MessageKind.CREATED_NOTICE, appointmentId, UUID.fromString(patient),
				Instant.now(), null, Instant.now());
		var second = messaging.enqueue(MessageKind.CREATED_NOTICE, appointmentId, UUID.fromString(patient),
				Instant.now(), null, Instant.now());
		assertThat(first).isPresent();
		assertThat(second.orElseThrow().id()).isEqualTo(first.orElseThrow().id());
		assertThat(outboxCount(appointment)).isEqualTo(1);

		dispatcher.processDue();
		String providerId = onlyMessage(admin(), appointment).get("providerMessageId").asString();
		assertThat(providerId).startsWith("DEMO-");
		OutboxDispatcher.Result again = dispatcher.processDue();
		assertThat(again.processed()).isZero();
		assertThat(onlyMessage(admin(), appointment).get("providerMessageId").asString()).isEqualTo(providerId);
	}

	@Test
	void processingDeliversWithTheSimulatedProviderAndKeepsTheFullHistory() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());

		JsonNode result = body(admin.post("/api/messaging/messages/process", "{}").andExpect(status().isOk()));
		assertThat(result.get("sent").asInt()).isGreaterThanOrEqualTo(1);

		JsonNode message = onlyMessage(admin, appointment);
		assertThat(message.get("status").asString()).isEqualTo("DELIVERED");
		assertThat(message.get("simulated").asBoolean()).isTrue();
		assertThat(message.get("provider").asString()).isEqualTo("SIMULATED");
		assertThat(message.get("attempts").asInt()).isEqualTo(1);
		JsonNode history = body(admin.get("/api/messaging/messages/" + message.get("id").asString() + "/history")
				.andExpect(status().isOk()));
		List<String> statuses = new ArrayList<>();
		history.forEach(h -> statuses.add(h.get("status").asString()));
		assertThat(statuses).containsExactly("PENDING", "SENDING", "SENT", "DELIVERED");
	}

	@Test
	void transientFailuresRetryWithBackoffThenDieAndAManualRetryRecovers() throws Exception {
		enable("FAIL_TRANSIENT");
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		String id = onlyMessage(admin, appointment).get("id").asString();

		Instant now = Instant.now();
		assertThat(dispatcher.processDue(now).retried()).isEqualTo(1);
		JsonNode afterFirst = onlyMessage(admin, appointment);
		assertThat(afterFirst.get("status").asString()).isEqualTo("PENDING");
		assertThat(afterFirst.get("attempts").asInt()).isEqualTo(1);
		assertThat(afterFirst.get("errorCode").asString()).isEqualTo("SIM_TRANSIENT");
		// Not due yet: the backoff keeps it waiting.
		assertThat(dispatcher.processDue(now).processed()).isZero();

		assertThat(dispatcher.processDue(now.plus(Duration.ofHours(1))).retried()).isEqualTo(1);
		OutboxDispatcher.Result last = dispatcher.processDue(now.plus(Duration.ofDays(1)));
		assertThat(last.failed()).isEqualTo(1);
		JsonNode dead = onlyMessage(admin, appointment);
		assertThat(dead.get("status").asString()).isEqualTo("DEAD");
		assertThat(dead.get("attempts").asInt()).isEqualTo(3);

		jdbc.sql("UPDATE messaging_setting SET simulation_outcome = 'DELIVER'").update();
		JsonNode retried = body(admin.post("/api/messaging/messages/" + id + "/retry", "{}").andExpect(status().isOk()));
		assertThat(retried.get("status").asString()).isEqualTo("PENDING");
		assertThat(retried.get("attempts").asInt()).isZero();
		dispatcher.processDue(Instant.now().plus(Duration.ofMinutes(1)));
		assertThat(onlyMessage(admin, appointment).get("status").asString()).isEqualTo("DELIVERED");
	}

	@Test
	void permanentFailuresAreNotRetriedAutomaticallyAndDeliveredMessagesCannotBeRetried() throws Exception {
		enable("FAIL_PERMANENT");
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		dispatcher.processDue(Instant.now());
		JsonNode failed = onlyMessage(admin, appointment);
		assertThat(failed.get("status").asString()).isEqualTo("FAILED");
		assertThat(failed.get("attempts").asInt()).isEqualTo(1);
		assertThat(dispatcher.processDue(Instant.now().plus(Duration.ofDays(2))).processed()).isZero();

		enable("DELIVER");
		String second = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		dispatcher.processDue(Instant.now());
		String delivered = onlyMessage(admin, second).get("id").asString();
		admin.post("/api/messaging/messages/" + delivered + "/retry", "{}").andExpect(status().isConflict());
		admin.post("/api/messaging/messages/" + delivered + "/cancel", "{}").andExpect(status().isConflict());
	}

	@Test
	void patientsWithoutConsentAreBlockedAtQueueTimeAndRevalidatedAtSendTime() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		ApiClient admin = admin();

		String noOptIn = createPatient(assistant, "SinPermiso", "300 111 2222");
		String blockedAppointment = createAppointment(assistant, noOptIn, futureSlot());
		JsonNode blocked = onlyMessage(admin, blockedAppointment);
		assertThat(blocked.get("status").asString()).isEqualTo("BLOCKED");
		assertThat(blocked.get("blockedReason").asString()).isEqualTo("NO_OPT_IN");

		String patient = optedInPatient(assistant);
		String appointment = createAppointment(assistant, patient, futureSlot());
		preference(assistant, patient, "OPT_OUT");
		dispatcher.processDue(Instant.now());
		JsonNode afterOptOut = onlyMessage(admin, appointment);
		assertThat(afterOptOut.get("status").asString()).isEqualTo("BLOCKED");
		assertThat(afterOptOut.get("blockedReason").asString()).isEqualTo("NO_OPT_IN");
		assertThat(afterOptOut.get("providerMessageId").isNull()).isTrue();

		String noPhone = createPatient(assistant, "SinTelefono", null);
		optIn(assistant, noPhone);
		assertThat(onlyMessage(admin, createAppointment(assistant, noPhone, futureSlot())).get("blockedReason").asString())
				.isEqualTo("NO_PHONE");
		String badPhone = createPatient(assistant, "TelefonoMalo", "1234567");
		optIn(assistant, badPhone);
		assertThat(onlyMessage(admin, createAppointment(assistant, badPhone, futureSlot())).get("blockedReason").asString())
				.isEqualTo("INVALID_PHONE");
	}

	@Test
	void cancellingAndReschedulingWithdrawPendingMessagesAndAnnounceTheChange() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String patient = optedInPatient(assistant);

		String toCancel = createAppointment(assistant, patient, futureSlot());
		assistant.post("/api/appointments/" + toCancel + "/transition", "{\"to\":\"CANCELADA\",\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isOk());
		JsonNode cancelled = messagesOf(admin, toCancel);
		assertThat(cancelled.size()).isEqualTo(2);
		assertThat(statusByKind(cancelled, "CREATED_NOTICE")).isEqualTo("CANCELLED");
		assertThat(statusByKind(cancelled, "CANCELLED_NOTICE")).isEqualTo("PENDING");

		String old = createAppointment(assistant, patient, futureSlot());
		confirm(old);
		JsonNode created = body(assistant.post("/api/appointments/" + old + "/reschedule",
				"{\"startsAt\":\"" + futureSlot() + "\",\"reason\":\"Pedido del paciente\"}").andExpect(status().isOk()));
		String replacement = created.get("id").asString();
		assertThat(statusByKind(messagesOf(admin, old), "CREATED_NOTICE")).isEqualTo("CANCELLED");
		assertThat(onlyMessage(admin, replacement).get("kind").asString()).isEqualTo("RESCHEDULED_NOTICE");
	}

	@Test
	void aPendingRescheduleNoticeIsWithdrawnWhenTheNewAppointmentIsCancelled() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String old = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		confirm(old);
		String replacement = body(assistant.post("/api/appointments/" + old + "/reschedule",
				"{\"startsAt\":\"" + futureSlot() + "\",\"reason\":\"Pedido del paciente\"}").andExpect(status().isOk()))
				.get("id").asString();

		assistant.post("/api/appointments/" + replacement + "/transition", "{\"to\":\"CANCELADA\",\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isOk());

		assertThat(statusByKind(messagesOf(admin, replacement), "RESCHEDULED_NOTICE")).isEqualTo("CANCELLED");
		assertThat(statusByKind(messagesOf(admin, replacement), "CANCELLED_NOTICE")).isEqualTo("PENDING");
	}

	@Test
	void aNoticeForAnAppointmentThatAlreadyStartedIsNeverSent() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		jdbc.sql("UPDATE appointment SET starts_at = now() - interval '2 hours', ends_at = now() - interval '1 hour' WHERE id = :id")
				.param("id", UUID.fromString(appointment)).update();

		admin.post("/api/messaging/messages/process", "").andExpect(status().isOk());

		assertThat(onlyMessage(admin, appointment).get("status").asString()).isEqualTo("BLOCKED");
		assertThat(onlyMessage(admin, appointment).get("blockedReason").asString()).isEqualTo("APPOINTMENT_PAST");
	}

	@Test
	void theOutboxIsTransactionalWithTheAppointment() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String patient = optedInPatient(assistant);
		Instant slot = futureSlot();
		createAppointment(assistant, patient, slot);
		long before = jdbc.sql("SELECT count(*) FROM message_outbox WHERE patient_id = :p")
				.param("p", UUID.fromString(patient)).query(Long.class).single();
		// Same slot: 409, the whole transaction rolls back and no message may remain.
		String clash = "{\"patientId\":\"" + patient + "\",\"reason\":\"x\",\"startsAt\":\"" + slot + "\",\"durationMinutes\":30}";
		assistant.post("/api/appointments", clash).andExpect(status().isConflict());
		long after = jdbc.sql("SELECT count(*) FROM message_outbox WHERE patient_id = :p")
				.param("p", UUID.fromString(patient)).query(Long.class).single();
		assertThat(after).isEqualTo(before);
	}

	private String appointmentStatus(String appointment) {
		return jdbc.sql("SELECT status FROM appointment WHERE id = :a").param("a", UUID.fromString(appointment)).query(String.class).single();
	}

	@Test
	void aDatabaseErrorWhileQueuingNeverPreventsSavingTheAppointment() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String patient = optedInPatient(assistant);

		whileRefusing("message_outbox", "kind <> 'CREATED_NOTICE'", () -> {
			String appointment = createAppointment(assistant, patient, futureSlot());
			assertThat(appointmentStatus(appointment)).isEqualTo("PROGRAMADA");
			assertThat(outboxCount(appointment)).isZero();
		});
	}

	@Test
	void anErrorInsideATransactionalCollaboratorLeavesTheAppointmentSavedAndNoHalfQueuedMessage() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String patient = optedInPatient(assistant);

		// The message row is written first and its audit record fails after it: neither may remain, the appointment must.
		whileRefusing("audit_event", "event_type <> 'MESSAGE_QUEUED'", () -> {
			String appointment = createAppointment(assistant, patient, futureSlot());
			assertThat(appointmentStatus(appointment)).isEqualTo("PROGRAMADA");
			assertThat(outboxCount(appointment)).isZero();
			assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'APPOINTMENT_CREATED' AND details->>'appointmentId' = :a")
					.param("a", appointment).query(Long.class).single()).isEqualTo(1L);
		});
	}

	@Test
	void whenTheCancellationNoticeFailsTheAppointmentIsCancelledAndItsPendingMessagesAreStillWithdrawn() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());

		whileRefusing("message_outbox", "kind <> 'CANCELLED_NOTICE'", () -> assistant
				.post("/api/appointments/" + appointment + "/transition", "{\"to\":\"CANCELADA\",\"reason\":\"Motivo de prueba\"}")
				.andExpect(status().isOk()));

		assertThat(appointmentStatus(appointment)).isEqualTo("CANCELADA");
		JsonNode message = onlyMessage(admin(), appointment);
		assertThat(message.get("kind").asString()).isEqualTo("CREATED_NOTICE");
		assertThat(message.get("status").asString()).isEqualTo("CANCELLED");
	}

	@Test
	void whenTheRescheduleNoticeFailsTheAppointmentIsStillRescheduled() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		String old = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		confirm(old);

		whileRefusing("message_outbox", "kind <> 'RESCHEDULED_NOTICE'", () -> {
			String replacement = body(assistant.post("/api/appointments/" + old + "/reschedule",
					"{\"startsAt\":\"" + futureSlot() + "\",\"reason\":\"Pedido del paciente\"}").andExpect(status().isOk())).get("id").asString();
			assertThat(appointmentStatus(replacement)).isEqualTo("PROGRAMADA");
			assertThat(outboxCount(replacement)).isZero();
		});

		assertThat(appointmentStatus(old)).isEqualTo("REPROGRAMADA");
		assertThat(onlyMessage(admin(), old).get("status").asString()).isEqualTo("CANCELLED");
	}

	@Test
	void concurrentWorkersNeverSendTheSameMessageTwice() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		List<String> appointments = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			appointments.add(createAppointment(assistant, optedInPatient(assistant), futureSlot()));
		}
		ExecutorService pool = Executors.newFixedThreadPool(4);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<?>> runs = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			runs.add(pool.submit(() -> {
				start.await();
				return dispatcher.processDue(Instant.now());
			}));
		}
		start.countDown();
		for (Future<?> run : runs) {
			run.get();
		}
		pool.shutdown();
		for (String appointment : appointments) {
			JsonNode message = onlyMessage(admin, appointment);
			assertThat(message.get("status").asString()).isEqualTo("DELIVERED");
			assertThat(message.get("attempts").asInt()).isEqualTo(1);
			long sending = jdbc.sql("SELECT count(*) FROM message_status_history WHERE outbox_id = :id AND status = 'SENDING'")
					.param("id", UUID.fromString(message.get("id").asString())).query(Long.class).single();
			assertThat(sending).isEqualTo(1);
		}
	}

	@Test
	void anInterruptedWorkerIsRecoveredWithoutLosingTheMessage() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());
		jdbc.sql("UPDATE message_outbox SET status = 'SENDING', attempts = 1, updated_at = now() - interval '1 hour' WHERE appointment_id = :a")
				.param("a", UUID.fromString(appointment)).update();
		dispatcher.processDue(Instant.now());
		JsonNode message = onlyMessage(admin, appointment);
		assertThat(message.get("status").asString()).isEqualTo("DELIVERED");
		assertThat(message.get("attempts").asInt()).isEqualTo(2);
	}

	@Test
	void theSendWindowAndTheCloudProviderHoldMessagesWithoutConsumingAttempts() throws Exception {
		enable("DELIVER");
		ApiClient assistant = assistant();
		ApiClient admin = admin();
		String appointment = createAppointment(assistant, optedInPatient(assistant), futureSlot());

		Instant noon = Instant.parse("2041-06-01T17:00:00Z");
		var local = noon.atZone(clinic.zone()).toLocalTime();
		String start = local.plusHours(2).withSecond(0).withNano(0).toString();
		String end = local.plusHours(3).withSecond(0).withNano(0).toString();
		jdbc.sql("UPDATE messaging_setting SET send_window_start = CAST(:s AS time), send_window_end = CAST(:e AS time)")
				.param("s", start).param("e", end).update();
		assertThat(dispatcher.processDue(noon.plus(Duration.ofDays(1))).processed()).isZero();
		assertThat(onlyMessage(admin, appointment).get("status").asString()).isEqualTo("PENDING");
		jdbc.sql("UPDATE messaging_setting SET send_window_start = NULL, send_window_end = NULL").update();

		admin.put("/api/messaging/connection", "{\"provider\":\"WHATSAPP_CLOUD\"}").andExpect(status().isOk());
		JsonNode connection = body(admin.get("/api/messaging/connection").andExpect(status().isOk()));
		assertThat(connection.get("status").asString()).isEqualTo("NOT_CONFIGURED");
		assertThat(connection.get("simulation").asBoolean()).isFalse();
		admin.post("/api/messaging/messages/process", "{}").andExpect(status().isConflict());
		JsonNode held = onlyMessage(admin, appointment);
		assertThat(held.get("status").asString()).isEqualTo("PENDING");
		assertThat(held.get("attempts").asInt()).isZero();
	}

	private static String statusByKind(JsonNode messages, String kind) {
		for (JsonNode m : messages) {
			if (kind.equals(m.get("kind").asString())) {
				return m.get("status").asString();
			}
		}
		throw new AssertionError("No " + kind + " message in " + messages);
	}
}
