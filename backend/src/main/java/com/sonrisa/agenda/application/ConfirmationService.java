package com.sonrisa.agenda.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.agenda.domain.AppointmentConfirmation;
import com.sonrisa.agenda.domain.ConfirmationStatus;
import com.sonrisa.agenda.domain.ConfirmationSummary;
import com.sonrisa.agenda.persistence.ConfirmationRepository;
import com.sonrisa.agenda.persistence.ConfirmationRepository.Candidate;
import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;

/**
 * State of the patient's confirmation of an appointment. It never touches the appointment itself: answering, expiring or
 * failing to reach the patient only changes {@code appointment_confirmation}. Every change is audited (ids and states only:
 * no token, no phone number, no message text) in the caller's transaction.
 */
@Service
public class ConfirmationService {

	private static final SecureRandom RANDOM = new SecureRandom();

	private final ConfirmationRepository repository;
	private final AuditService audit;
	private final Clock clock;

	ConfirmationService(ConfirmationRepository repository, AuditService audit, Clock clock) {
		this.repository = repository;
		this.audit = audit;
		this.clock = clock;
	}

	/** Opens the request of an appointment. The deadline is {@code window} after now, never later than the appointment itself. */
	@Transactional
	public AppointmentConfirmation open(UUID appointmentId, UUID patientId, Instant appointmentStartsAt, Duration window,
			Instant now) {
		Instant expires = window == null || now.plus(window).isAfter(appointmentStartsAt) ? appointmentStartsAt : now.plus(window);
		if (expires.isBefore(now)) {
			expires = now;
		}
		AppointmentConfirmation c = new AppointmentConfirmation(UUID.randomUUID(), appointmentId, patientId,
				appointmentStartsAt, newToken(), ConfirmationStatus.PENDIENTE, null, now, expires, null, null);
		repository.insert(c);
		record(AuditEventType.CONFIRMATION_REQUESTED, AuditOutcome.SUCCESS, c, Map.of("expiresAt", expires.toString()));
		return c;
	}

	@Transactional(readOnly = true)
	public Optional<AppointmentConfirmation> find(UUID id) {
		return repository.find(id);
	}

	@Transactional(readOnly = true)
	public Optional<AppointmentConfirmation> findByToken(String token) {
		return repository.findByToken(token);
	}

	@Transactional(readOnly = true)
	public Optional<AppointmentConfirmation> pendingOf(UUID appointmentId) {
		return repository.pendingOf(appointmentId);
	}

	@Transactional(readOnly = true)
	public Optional<ConfirmationRepository.AppointmentState> appointmentState(UUID appointmentId) {
		return repository.appointmentState(appointmentId);
	}

	@Transactional(readOnly = true)
	public boolean responseAlreadyRecorded(String responseMessageId) {
		return repository.responseMessageExists(responseMessageId);
	}

	/** Atomic: true for exactly one caller. {@code limit} is the last instant an answer is still accepted. */
	@Transactional
	public boolean answer(AppointmentConfirmation c, ConfirmationStatus answer, String responseMessageId, Instant now,
			Instant limit) {
		if (!answer.answered() || repository.answer(c.id(), answer, responseMessageId, now, limit) != 1) {
			return false;
		}
		record(AuditEventType.CONFIRMATION_ANSWERED, AuditOutcome.SUCCESS, c, Map.of("answer", answer.name()));
		return true;
	}

	@Transactional
	public boolean expire(AppointmentConfirmation c, String reason, Instant now) {
		if (repository.expire(c.id(), reason, now) != 1) {
			return false;
		}
		record(AuditEventType.CONFIRMATION_EXPIRED, AuditOutcome.SUCCESS, c, Map.of("reason", reason));
		return true;
	}

	/** Marks every open request past its deadline as VENCIDA (sweep of the scheduler). */
	@Transactional
	public int expireDue(Instant now) {
		List<AppointmentConfirmation> expired = repository.expireDue(now);
		expired.forEach(c -> record(AuditEventType.CONFIRMATION_EXPIRED, AuditOutcome.SUCCESS, c, Map.of("reason", "SIN_RESPUESTA")));
		return expired.size();
	}

	/** Serialises the changes of one request until the caller's transaction ends. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void lock(UUID id) {
		repository.lock(id);
	}

	@Transactional
	public boolean markNoContact(UUID id, String reason, Instant now) {
		Optional<AppointmentConfirmation> c = repository.find(id);
		if (c.isEmpty() || repository.markNoContact(id, reason, now) != 1) {
			return false;
		}
		record(AuditEventType.CONFIRMATION_NO_CONTACT, AuditOutcome.FAILURE, c.get(), Map.of("reason", reason));
		return true;
	}

	@Transactional
	public boolean reopen(UUID id, Instant now) {
		Optional<AppointmentConfirmation> c = repository.find(id);
		if (c.isEmpty() || repository.reopen(id, now) != 1) {
			return false;
		}
		record(AuditEventType.CONFIRMATION_REOPENED, AuditOutcome.SUCCESS, c.get(), Map.of());
		return true;
	}

	@Transactional(readOnly = true)
	public List<Candidate> dueFirstReminders(Instant now, int leadMinutes, int limit) {
		return repository.dueFirstReminders(now, leadMinutes, limit);
	}

	@Transactional(readOnly = true)
	public List<Candidate> dueFollowups(Instant now, int leadMinutes, int limit) {
		return repository.dueFollowups(now, leadMinutes, limit);
	}

	/** For the agenda: the latest request of each appointment. */
	@Transactional(readOnly = true)
	public Map<UUID, ConfirmationSummary> summaries(Collection<UUID> appointmentIds) {
		return repository.summariesOf(appointmentIds, Instant.now(clock));
	}

	private void record(AuditEventType type, AuditOutcome outcome, AppointmentConfirmation c, Map<String, Object> extra) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("area", "confirmation");
		details.put("confirmationId", c.id().toString());
		details.put("appointmentId", c.appointmentId().toString());
		details.put("patientId", c.patientId().toString());
		details.putAll(extra);
		audit.record(type, outcome, null, null, null, details);
	}

	private static String newToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
}
