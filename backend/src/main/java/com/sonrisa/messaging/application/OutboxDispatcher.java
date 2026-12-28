package com.sonrisa.messaging.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.agenda.application.ConfirmationService;
import com.sonrisa.agenda.domain.AppointmentConfirmation;
import com.sonrisa.agenda.domain.ConfirmationStatus;
import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.messaging.domain.MessageStatus;
import com.sonrisa.messaging.domain.MessageTemplate;
import com.sonrisa.messaging.domain.MessagingSettings;
import com.sonrisa.messaging.domain.OutboundMessage;
import com.sonrisa.messaging.domain.ProviderKind;
import com.sonrisa.messaging.persistence.MessagingRepository;
import com.sonrisa.messaging.port.MessagingProvider;
import com.sonrisa.messaging.port.OutboundRequest;
import com.sonrisa.messaging.port.SendResult;
import com.sonrisa.patient.application.CommunicationCheck;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.shared.web.ApiException;

/**
 * Takes due outbox messages and hands them to the active {@link MessagingProvider}. Each message is processed in three short
 * steps so that the provider call is never inside a database transaction: (1) claim (PENDING to SENDING, one winner),
 * (2) provider call, (3) record the outcome. Consent is checked again at send time. Retries use exponential backoff and end in
 * DEAD after {@code max-attempts}. A message interrupted between (1) and (3) with a real provider has an uncertain outcome and is
 * never sent again on its own.
 */
@Service
public class OutboxDispatcher {

	private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
	private static final Duration STUCK_AFTER = Duration.ofMinutes(10);
	private static final int BATCH = 50;
	private static final String UNCERTAIN_DETAIL =
			"Resultado incierto: Meta pudo haber recibido el mensaje. Revise el estado antes de reintentar.";

	public record Result(int processed, int sent, int failed, int blocked, int retried) {
		static Result empty() {
			return new Result(0, 0, 0, 0, 0);
		}
	}

	private enum Outcome { SENT, FAILED, BLOCKED, RETRIED, SKIPPED }

	private final MessagingRepository repository;
	private final PatientService patients;
	private final ClinicService clinic;
	private final AuditService audit;
	private final Clock clock;
	private final TransactionTemplate tx;
	private final Map<ProviderKind, MessagingProvider> providers = new HashMap<>();
	private final int maxAttempts;
	private final Duration baseDelay;
	private final String defaultCountryCode;
	private final ConfirmationService confirmations;
	private final ConfirmationMessaging confirmationMessaging;

	OutboxDispatcher(MessagingRepository repository, PatientService patients, ClinicService clinic, AuditService audit,
			Clock clock, PlatformTransactionManager transactionManager, java.util.List<MessagingProvider> providerBeans,
			@Value("${sonrisa.messaging.max-attempts:3}") int maxAttempts,
			@Value("${sonrisa.messaging.retry-base-delay:PT5M}") Duration baseDelay,
			@Value("${sonrisa.messaging.default-country-code:57}") String defaultCountryCode,
			ConfirmationService confirmations, ConfirmationMessaging confirmationMessaging) {
		this.repository = repository;
		this.patients = patients;
		this.clinic = clinic;
		this.audit = audit;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
		providerBeans.forEach(p -> providers.put(p.kind(), p));
		this.maxAttempts = maxAttempts;
		this.baseDelay = baseDelay;
		this.defaultCountryCode = defaultCountryCode;
		this.confirmations = confirmations;
		this.confirmationMessaging = confirmationMessaging;
	}

	/** Processes what is due now. 409 when the active provider cannot send yet, so nothing is consumed. */
	public Result processDue() {
		return processDue(Instant.now(clock));
	}

	public Result processDue(Instant now) {
		MessagingSettings settings = repository.settings();
		if (!settings.notificationsEnabled() || !insideWindow(settings, now)) {
			return Result.empty();
		}
		MessagingProvider provider = providers.get(repository.connection().provider());
		if (provider == null || !provider.ready()) {
			throw new ApiException(HttpStatus.CONFLICT, provider == null ? "El proveedor no está disponible."
					: provider.notReadyReason());
		}
		tx.executeWithoutResult(s -> releaseStuck(now));
		int sent = 0;
		int failed = 0;
		int blocked = 0;
		int retried = 0;
		int processed = 0;
		for (UUID id : repository.dueIds(now, BATCH)) {
			Outcome outcome;
			try {
				outcome = process(id, provider, now);
			}
			catch (RuntimeException ex) {
				log.error("Unexpected error processing message {}", id, ex);
				continue;
			}
			switch (outcome) {
				case SENT -> sent++;
				case FAILED -> failed++;
				case BLOCKED -> blocked++;
				case RETRIED -> retried++;
				case SKIPPED -> {
					continue;
				}
			}
			processed++;
		}
		return new Result(processed, sent, failed, blocked, retried);
	}

	private Outcome process(UUID id, MessagingProvider provider, Instant now) {
		// (1) claim: only one worker wins, so a message is never processed twice.
		Optional<OutboundMessage> claimed = tx.execute(s -> {
			if (!repository.claim(id, provider.kind(), now, Instant.now(clock))) {
				return Optional.<OutboundMessage>empty();
			}
			OutboundMessage m = repository.find(id).orElseThrow();
			repository.addHistory(id, MessageStatus.SENDING.name(), "Intento " + m.attempts(), now);
			return Optional.of(m);
		});
		if (claimed == null || claimed.isEmpty()) {
			return Outcome.SKIPPED;
		}
		OutboundMessage message = claimed.get();

		// A notice held back until after the appointment tells the patient nothing: it is never sent late.
		if (message.appointmentId() != null && confirmations.appointmentState(message.appointmentId())
				.filter(a -> a.startsAt().isBefore(now)).isPresent()) {
			return block(message, "APPOINTMENT_PAST", now);
		}

		// Re-validate right before sending: consent may have been withdrawn since the message was queued.
		CommunicationCheck check = patients.communicationAllowed(message.patientId(), "WHATSAPP");
		if (!check.allowed()) {
			return block(message, check.reason(), now);
		}
		Optional<String> phone = patients.contactPhone(message.patientId())
				.flatMap(p -> PhoneNormalizer.toE164(p, defaultCountryCode));
		if (phone.isEmpty()) {
			return block(message, "INVALID_PHONE", now);
		}
		MessageTemplate template = repository.templates().stream().filter(t -> t.id().equals(message.templateId()))
				.findFirst().orElse(null);
		if (template == null || !template.active()) {
			return block(message, "TEMPLATE_UNAVAILABLE", now);
		}
		if (provider.kind() == ProviderKind.WHATSAPP_CLOUD && !"APPROVED".equals(template.approvalStatus())) {
			return block(message, "TEMPLATE_NOT_APPROVED", now);
		}

		if (!provider.recipientAllowed(phone.get())) {
			return block(message, "RECIPIENT_NOT_ALLOWED", now);
		}
		Map<String, String> variables = Map.of();
		if (provider.kind() == ProviderKind.WHATSAPP_CLOUD) {
			Optional<Map<String, String>> extracted = TemplateVariables.extract(template.bodyPreview(), message.renderedText());
			if (extracted.isEmpty()) {
				return block(message, "TEMPLATE_RENDER_MISMATCH", now);
			}
			variables = extracted.get();
		}

		// A template with confirmation buttons is only worth sending while its request is still open.
		List<String> buttons = List.of();
		if (template.confirmationButtons()) {
			Optional<AppointmentConfirmation> request = repository.confirmationIdOf(message.id()).flatMap(confirmations::find);
			if (request.isEmpty() || request.get().status() != ConfirmationStatus.PENDIENTE) {
				return block(message, "CONFIRMATION_CLOSED", now);
			}
			buttons = ConfirmationPayload.buttons(request.get().token());
		}

		// (2) provider call, outside any transaction.
		SendResult result;
		try {
			result = provider.send(new OutboundRequest(message.dedupeKey(), template.metaName(), template.language(),
					variables, phone.get(), message.renderedText(), buttons));
		}
		catch (RuntimeException ex) {
			result = SendResult.failure("PROVIDER_ERROR", "El proveedor falló de forma inesperada.", true);
		}

		// (3) record the outcome.
		SendResult outcome = result;
		return tx.execute(s -> record(message, outcome, now));
	}

	private Outcome block(OutboundMessage message, String reason, Instant now) {
		tx.executeWithoutResult(s -> {
			repository.setStatus(message.id(), MessageStatus.SENDING, MessageStatus.BLOCKED, reason, null, false, now);
			repository.addHistory(message.id(), MessageStatus.BLOCKED.name(), "No se envió: " + reason, now);
			audit.record(AuditEventType.MESSAGE_BLOCKED, AuditOutcome.SUCCESS, null, null, null,
					MessagingService.auditDetails(message.id(), message.kind(), message.appointmentId(), message.provider(), reason));
			confirmationMessaging.messageUnreachable(message.id(), reason, now);
		});
		return Outcome.BLOCKED;
	}

	private Outcome record(OutboundMessage message, SendResult result, Instant now) {
		if (result.accepted()) {
			if (!repository.recordSendResult(message.id(), result.delivered() ? MessageStatus.DELIVERED : MessageStatus.SENT,
					result.providerMessageId(), now, result.delivered() ? now : null, null, null, null, now)) {
				return alreadyDecided(message);
			}
			repository.addHistory(message.id(), MessageStatus.SENT.name(), "Aceptado por el proveedor", now);
			if (result.delivered()) {
				repository.addHistory(message.id(), MessageStatus.DELIVERED.name(), "Entrega informada por el proveedor", now);
			}
			audit.record(AuditEventType.MESSAGE_SENT, AuditOutcome.SUCCESS, null, null, null,
					MessagingService.auditDetails(message.id(), message.kind(), message.appointmentId(), message.provider(), null));
			return Outcome.SENT;
		}
		boolean exhausted = message.attempts() >= maxAttempts;
		if (result.retryable() && !exhausted) {
			Instant next = now.plus(baseDelay.multipliedBy(1L << Math.min(message.attempts() - 1, 10)));
			if (!repository.recordSendResult(message.id(), MessageStatus.PENDING, null, null, null, next, result.errorCode(),
					result.errorDetail(), now)) {
				return alreadyDecided(message);
			}
			repository.addHistory(message.id(), MessageStatus.PENDING.name(),
					"Falló (" + result.errorCode() + "); nuevo intento programado", now);
			audit.record(AuditEventType.MESSAGE_FAILED, AuditOutcome.FAILURE, null, null, null,
					MessagingService.auditDetails(message.id(), message.kind(), message.appointmentId(), message.provider(),
							result.errorCode()));
			return Outcome.RETRIED;
		}
		MessageStatus terminal = result.retryable() ? MessageStatus.DEAD : MessageStatus.FAILED;
		if (!repository.recordSendResult(message.id(), terminal, null, null, null, null, result.errorCode(),
				result.errorDetail(), now)) {
			return alreadyDecided(message);
		}
		String detail = terminal == MessageStatus.DEAD ? "Intentos agotados (" + result.errorCode() + ")"
				: SendResult.OUTCOME_UNKNOWN.equals(result.errorCode())
						? UNCERTAIN_DETAIL
						: "Falla permanente (" + result.errorCode() + ")";
		repository.addHistory(message.id(), terminal.name(), detail, now);
		audit.record(AuditEventType.MESSAGE_FAILED, AuditOutcome.FAILURE, null, null, null,
				MessagingService.auditDetails(message.id(), message.kind(), message.appointmentId(), message.provider(),
						result.errorCode()));
		// An uncertain outcome may still have reached the patient, so only a certain failure means "no contact".
		if (!SendResult.OUTCOME_UNKNOWN.equals(result.errorCode())) {
			confirmationMessaging.messageUnreachable(message.id(), result.errorCode(), now);
		}
		return Outcome.FAILED;
	}

	/** A webhook or an administrator changed the message while its answer was on the way: that state stands. */
	private static Outcome alreadyDecided(OutboundMessage message) {
		log.warn("The answer for message {} arrived after its state had already changed", message.id());
		return Outcome.SKIPPED;
	}

	private void releaseStuck(Instant now) {
		Instant olderThan = now.minus(STUCK_AFTER);
		for (UUID id : repository.releaseStuckSimulated(olderThan, now)) {
			repository.addHistory(id, MessageStatus.PENDING.name(), "Recuperado tras un proceso interrumpido", now);
		}
		// The process died around the call to Meta: it may have accepted the message, so resending could duplicate it.
		for (UUID id : repository.failStuckAsUnknown(olderThan, "El envío se interrumpió: no se sabe si el mensaje salió.", now)) {
			OutboundMessage message = repository.find(id).orElseThrow();
			repository.addHistory(id, MessageStatus.FAILED.name(), UNCERTAIN_DETAIL, now);
			audit.record(AuditEventType.MESSAGE_FAILED, AuditOutcome.FAILURE, null, null, null, MessagingService.auditDetails(id,
					message.kind(), message.appointmentId(), message.provider(), SendResult.OUTCOME_UNKNOWN));
		}
	}

	private boolean insideWindow(MessagingSettings settings, Instant now) {
		LocalTime start = settings.sendWindowStart();
		LocalTime end = settings.sendWindowEnd();
		if (start == null || end == null) {
			return true;
		}
		LocalTime local = now.atZone(clinic.zone()).toLocalTime();
		return start.isBefore(end) ? !local.isBefore(start) && local.isBefore(end) : !local.isBefore(start) || local.isBefore(end);
	}
}
