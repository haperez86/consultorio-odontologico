package com.sonrisa.agenda.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.agenda.domain.AppointmentOperation;
import com.sonrisa.agenda.domain.AppointmentOperation.State;
import com.sonrisa.agenda.persistence.AppointmentOperationRepository;
import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.shared.web.ApiException;

/**
 * Idempotent creation of appointments. An operation is registered first, then creates at most one appointment in the same
 * transaction that marks it completed, or is abandoned and can never create one. Every step on a key runs under its
 * advisory lock, so simultaneous requests see each other's committed result.
 */
@Service
public class AppointmentOperationService {

	public static final String MISMATCH = "IDEMPOTENCY_MISMATCH";
	public static final String UNKNOWN = "OPERATION_UNKNOWN";
	public static final String ABANDONED = "OPERATION_ABANDONED";
	public static final String PENDING = "OPERATION_PENDING";

	/** The appointment of an operation; {@code replayed} when an earlier request had already created it. */
	public record Created(AppointmentView appointment, boolean replayed) {
	}

	public record Registered(AppointmentOperation operation, boolean created) {
	}

	private final AppointmentOperationRepository repository;
	private final AppointmentService appointments;
	private final PatientService patients;
	private final AuditService audit;

	AppointmentOperationService(AppointmentOperationRepository repository, AppointmentService appointments,
			PatientService patients, AuditService audit) {
		this.repository = repository;
		this.appointments = appointments;
		this.patients = patients;
		this.audit = audit;
	}

	@Transactional
	public Registered register(SonrisaUserDetails actor, UUID key, AppointmentCommand.Create command) {
		repository.lock(actor.id(), key);
		String hash = hash(command);
		Optional<AppointmentOperation> existing = repository.find(actor.id(), key);
		if (existing.isPresent()) {
			requireSame(existing.get(), hash);
			return new Registered(existing.get(), false);
		}
		patients.requireActive(command.patientId());
		if (!repository.insert(actor.id(), key, command.patientId(), command.startsAt(), hash)) {
			throw new ApiException(HttpStatus.CONFLICT,
					"Tienes un envío de cita sin confirmar para este paciente. Resuélvelo antes de enviar otro.", PENDING);
		}
		return new Registered(get(actor, key), true);
	}

	@Transactional
	public Created create(SonrisaUserDetails actor, UUID key, AppointmentCommand.Create command) {
		repository.lock(actor.id(), key);
		AppointmentOperation operation = repository.find(actor.id(), key).orElseThrow(() -> new ApiException(
				HttpStatus.CONFLICT, "El envío no está registrado: la cita no se creó.", UNKNOWN));
		requireSame(operation, hash(command));
		return switch (operation.state()) {
			case ABANDONED -> throw new ApiException(HttpStatus.CONFLICT,
					"Este envío se descartó: la cita no se creó.", ABANDONED);
			// Before any validation: the result already exists, whatever has happened to the patient or service since.
			case COMPLETED -> new Created(appointments.get(operation.appointmentId()), true);
			case PENDING -> {
				AppointmentView created = appointments.create(actor, command);
				repository.complete(actor.id(), key, created.appointment().id());
				yield new Created(created, false);
			}
		};
	}

	/** Makes the key unable to create anything, or reports that it already did. */
	@Transactional
	public AppointmentOperation abandon(SonrisaUserDetails actor, UUID key) {
		repository.lock(actor.id(), key);
		if (get(actor, key).state() == State.PENDING) {
			repository.abandon(actor.id(), key);
		}
		return get(actor, key);
	}

	@Transactional
	public void acknowledge(SonrisaUserDetails actor, UUID key) {
		repository.lock(actor.id(), key);
		get(actor, key);
		repository.acknowledge(actor.id(), key);
	}

	@Transactional(readOnly = true)
	public AppointmentOperation get(SonrisaUserDetails actor, UUID key) {
		return repository.find(actor.id(), key)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No existe ese envío.", UNKNOWN));
	}

	@Transactional(readOnly = true)
	public List<AppointmentOperation> open(SonrisaUserDetails actor) {
		return repository.open(actor.id());
	}

	/** Called once the refused request has rolled back. Identifiers only, never the content. */
	@Transactional
	public void auditMismatch(SonrisaUserDetails actor, UUID key) {
		audit.record(AuditEventType.APPOINTMENT_CREATED, AuditOutcome.FAILURE, actor.id(), actor.username(), null,
				Map.of("code", MISMATCH, "key", key.toString()));
	}

	private void requireSame(AppointmentOperation operation, String hash) {
		if (operation.requestHash().equals(hash)) {
			return;
		}
		throw new ApiException(HttpStatus.CONFLICT,
				"La clave de idempotencia ya se usó con datos distintos. La cita no se creó.", MISMATCH);
	}

	/** Digest of the request as it would be stored; length-prefixed so that no two requests read the same. */
	private static String hash(AppointmentCommand.Create command) {
		StringBuilder canonical = new StringBuilder();
		for (Object value : new Object[] { command.patientId(), command.serviceId(), normalized(command.reason()),
				command.startsAt().truncatedTo(ChronoUnit.MICROS), command.durationMinutes(),
				normalized(command.adminNotes()) }) {
			String text = value == null ? null : value.toString();
			canonical.append(text == null ? "-" : text.length() + ":" + text).append('|');
		}
		try {
			return HexFormat.of().formatHex(
					MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String normalized(String text) {
		return text == null || text.isBlank() ? null : text.strip();
	}
}
