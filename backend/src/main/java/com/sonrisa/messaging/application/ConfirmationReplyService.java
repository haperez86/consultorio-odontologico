package com.sonrisa.messaging.application;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.agenda.application.ConfirmationService;
import com.sonrisa.agenda.domain.AppointmentConfirmation;
import com.sonrisa.agenda.domain.AppointmentStatus;
import com.sonrisa.agenda.domain.ConfirmationStatus;
import com.sonrisa.agenda.persistence.ConfirmationRepository.AppointmentState;
import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.messaging.domain.MessagingSettings.NoResponseAction;
import com.sonrisa.messaging.persistence.MessagingRepository;
import com.sonrisa.patient.application.PatientService;

import tools.jackson.databind.JsonNode;

/**
 * Applies the patient's tap on "Confirmar cita" / "Rechazar cita". The answer is accepted only if EVERY check holds, and then
 * it changes the confirmation request and nothing else: never the appointment (approved exception to FL-02 / RF-016).
 *
 * <p>Checks, in order: the event was not applied before; the opaque token names an open request; the message the patient
 * answered ({@code context.id}) is a message of that request; the label of the button says the same as its payload; the
 * sender's phone is the patient's; the appointment is still
 * active and in the same slot; the request is still open and inside its deadline. A phone number alone never finds an
 * appointment. Every refusal is audited with a reason and changes nothing. Runs in the webhook's transaction.
 */
@Service
class ConfirmationReplyService {

	private static final Logger log = LoggerFactory.getLogger(ConfirmationReplyService.class);

	private final ConfirmationService confirmations;
	private final MessagingRepository repository;
	private final PatientService patients;
	private final AuditService audit;
	private final Clock clock;
	private final String defaultCountryCode;

	ConfirmationReplyService(ConfirmationService confirmations, MessagingRepository repository, PatientService patients,
			AuditService audit, Clock clock, @Value("${sonrisa.messaging.default-country-code:57}") String defaultCountryCode) {
		this.confirmations = confirmations;
		this.repository = repository;
		this.patients = patients;
		this.audit = audit;
		this.clock = clock;
		this.defaultCountryCode = defaultCountryCode;
	}

	/**
	 * @param senderDigits the sender's phone as WhatsApp writes it (digits), or blank when Meta omitted it
	 * @return true when the answer was applied
	 */
	@Transactional
	boolean handle(JsonNode message, String senderDigits, Instant now) {
		Optional<ConfirmationPayload.Parsed> parsed = ConfirmationPayload.parse(message.path("button").path("payload").asString(""));
		if (parsed.isEmpty()) {
			// A button of another template: not a confirmation answer, nothing to do.
			return false;
		}
		ConfirmationStatus answer = parsed.get().answer();
		String replyId = message.path("id").asString("");
		if (replyId.isBlank()) {
			return reject(null, answer, "MISSING_MESSAGE_ID");
		}
		if (confirmations.responseAlreadyRecorded(replyId)) {
			return reject(null, answer, "DUPLICATE_EVENT");
		}
		Optional<AppointmentConfirmation> found = confirmations.findByToken(parsed.get().token());
		if (found.isEmpty()) {
			return reject(null, answer, "UNKNOWN_TOKEN");
		}
		AppointmentConfirmation c = found.get();
		String contextId = message.path("context").path("id").asString("");
		if (contextId.isBlank() || !repository.belongsToConfirmation(c.id(), contextId)) {
			return reject(c, answer, "CONTEXT_MISMATCH");
		}
		if (!ConfirmationPayload.labelMatches(answer, message.path("button").path("text").asString(""))) {
			// The approved template does not have our buttons in our order: what the patient meant is not certain, so nothing is recorded.
			return reject(c, answer, "BUTTON_MISMATCH");
		}
		if (senderDigits == null || senderDigits.isBlank()) {
			// Meta omits the number when the patient uses a username: without it the sender cannot be checked.
			return reject(c, answer, "PHONE_UNVERIFIABLE");
		}
		if (!samePhone(c, senderDigits)) {
			return reject(c, answer, "PHONE_MISMATCH");
		}
		Optional<AppointmentState> state = confirmations.appointmentState(c.appointmentId());
		if (state.isEmpty()) {
			return reject(c, answer, "APPOINTMENT_NOT_ACTIVE");
		}
		String appointmentProblem = appointmentProblem(state.get(), c);
		if (appointmentProblem != null) {
			return reject(c, answer, appointmentProblem);
		}
		if (c.status().answered()) {
			return reject(c, answer, "ALREADY_ANSWERED");
		}
		if (c.status() == ConfirmationStatus.VENCIDA) {
			return reject(c, answer, "EXPIRED");
		}
		if (c.status() != ConfirmationStatus.PENDIENTE) {
			return reject(c, answer, "NOT_PENDING");
		}
		Instant eventTime = eventTime(message, now);
		boolean expiresRequest = repository.settings().noResponseAction() == NoResponseAction.MARK_EXPIRED;
		// KEEP_PENDING: the deadline only marks the request as "sin respuesta"; an answer is welcome until the appointment starts.
		Instant limit = expiresRequest ? c.expiresAt() : c.appointmentStartsAt();
		if (eventTime.isAfter(limit)) {
			if (expiresRequest) {
				confirmations.expire(c, "SIN_RESPUESTA", now);
			}
			return reject(c, answer, "EXPIRED");
		}
		if (!confirmations.answer(c, answer, replyId, eventTime, limit)) {
			// Another answer won the race (or the request just expired): re-read to say why this one was refused.
			Optional<AppointmentConfirmation> current = confirmations.find(c.id());
			return reject(c, answer, current.isPresent() && current.get().status().answered() ? "ALREADY_ANSWERED" : "NOT_PENDING");
		}
		return true;
	}

	private boolean samePhone(AppointmentConfirmation c, String senderDigits) {
		String patientDigits = patients.contactPhone(c.patientId()).flatMap(p -> PhoneNormalizer.toE164(p, defaultCountryCode))
				.map(e164 -> e164.replaceAll("\\D", "")).orElse("");
		return !patientDigits.isEmpty() && patientDigits.equals(senderDigits.replaceAll("\\D", ""));
	}

	private static String appointmentProblem(AppointmentState state, AppointmentConfirmation c) {
		if (state.status() == AppointmentStatus.CANCELADA) {
			return "APPOINTMENT_CANCELLED";
		}
		if (state.status() == AppointmentStatus.REPROGRAMADA) {
			return "APPOINTMENT_RESCHEDULED";
		}
		if (state.status() != AppointmentStatus.PROGRAMADA && state.status() != AppointmentStatus.PENDIENTE_CONFIRMACION
				&& state.status() != AppointmentStatus.CONFIRMADA) {
			return "APPOINTMENT_NOT_ACTIVE";
		}
		return state.startsAt().equals(c.appointmentStartsAt()) ? null : "APPOINTMENT_CHANGED";
	}

	/** When the patient tapped (the event's own timestamp), never later than now: a late webhook delivery is not a late answer. */
	private Instant eventTime(JsonNode message, Instant now) {
		try {
			Instant tapped = Instant.ofEpochSecond(Long.parseLong(message.path("timestamp").asString("")));
			return tapped.isAfter(now) ? now : tapped;
		}
		catch (RuntimeException ex) {
			return now;
		}
	}

	private boolean reject(AppointmentConfirmation c, ConfirmationStatus answer, String reason) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("area", "confirmation");
		details.put("reason", reason);
		details.put("answer", answer.name());
		if (c != null) {
			details.put("confirmationId", c.id().toString());
			details.put("appointmentId", c.appointmentId().toString());
			details.put("patientId", c.patientId().toString());
		}
		audit.record(AuditEventType.CONFIRMATION_REPLY_REJECTED, AuditOutcome.FAILURE, null, null, null, details);
		log.info("A WhatsApp confirmation answer was refused: {}", reason);
		return false;
	}
}
