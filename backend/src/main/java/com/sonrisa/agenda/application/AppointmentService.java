package com.sonrisa.agenda.application;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.agenda.domain.Appointment;
import com.sonrisa.agenda.domain.AppointmentStateMachine;
import com.sonrisa.agenda.domain.AppointmentStatus;
import com.sonrisa.agenda.domain.ConfirmationSummary;
import com.sonrisa.agenda.domain.Reminder;
import com.sonrisa.agenda.persistence.AppointmentRepository;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.catalog.application.CatalogService;
import com.sonrisa.catalog.application.ServiceSummary;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.application.PatientBrief;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.shared.messaging.AppointmentMessageEvent;
import com.sonrisa.shared.web.ApiException;

/**
 * Scheduling use cases (RF-011..RF-014, RF-018). Every write runs in one transaction together with its history
 * event and audit entry. Overlaps are guaranteed by the {@code appointment_no_overlap} exclusion constraint, so
 * concurrent reservations of the same slot cannot both succeed.
 */
@Service
public class AppointmentService {

	public static final String SLOT_TAKEN = "La franja seleccionada ya está ocupada por otra cita.";
	public static final String TRANSITION_NOT_ALLOWED = "Transición de estado no permitida.";
	public static final int MAX_RANGE_DAYS = 62;
	static final int MIN_DURATION = 5;
	static final int MAX_DURATION = 480;
	private static final String OVERLAP_SQLSTATE = "23P01";
	/** Margin for booking a patient who just walked in: the chosen minute may be slightly behind when it is saved. */
	static final Duration PAST_TOLERANCE = Duration.ofMinutes(5);

	private final AppointmentRepository repository;
	private final PatientService patients;
	private final CatalogService catalog;
	private final AgendaAudit audit;
	private final Clock clock;
	private final long reminderLeadHours;
	private final ApplicationEventPublisher events;
	private final ConfirmationService confirmations;

	AppointmentService(AppointmentRepository repository, PatientService patients, CatalogService catalog,
			AgendaAudit audit, Clock clock, @Value("${sonrisa.agenda.reminder-lead-hours:24}") long reminderLeadHours,
			ApplicationEventPublisher events, ConfirmationService confirmations) {
		this.repository = repository;
		this.patients = patients;
		this.catalog = catalog;
		this.audit = audit;
		this.clock = clock;
		this.reminderLeadHours = reminderLeadHours;
		this.events = events;
		this.confirmations = confirmations;
	}

	// ---- queries ----------------------------------------------------------------------------------

	@Transactional(readOnly = true)
	public List<AppointmentView> list(Instant from, Instant to, AppointmentStatus status, UUID patientId) {
		if (!from.isBefore(to)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El inicio del rango debe ser anterior a su fin.");
		}
		if (Duration.between(from, to).compareTo(Duration.ofDays(MAX_RANGE_DAYS)) > 0) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"El rango de consulta no puede superar " + MAX_RANGE_DAYS + " días.");
		}
		return views(repository.list(from, to, status, patientId), false);
	}

	@Transactional(readOnly = true)
	public AppointmentView get(UUID id) {
		return views(List.of(find(id)), true).get(0);
	}

	/** Appointment views for already loaded appointments (used by the dashboard). */
	@Transactional(readOnly = true)
	public List<AppointmentView> viewsOf(List<Appointment> appointments) {
		return views(appointments, false);
	}

	// ---- commands ---------------------------------------------------------------------------------

	@Transactional
	public AppointmentView create(SonrisaUserDetails actor, AppointmentCommand.Create command) {
		if (command.serviceId() == null && blankToNull(command.reason()) == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el servicio o el motivo de la cita.");
		}
		requireNotPast(command.startsAt());
		patients.requireActive(command.patientId());
		ServiceSummary service = command.serviceId() == null ? null : catalog.requireActive(command.serviceId());
		int minutes = resolveDuration(command.durationMinutes(), service);
		Instant endsAt = command.startsAt().plus(Duration.ofMinutes(minutes));
		UUID id = UUID.randomUUID();
		insertChecked(id, command.patientId(), command.serviceId(), blankToNull(command.reason()), command.startsAt(),
				endsAt, blankToNull(command.adminNotes()), null, actor.id());
		repository.insertReminder(UUID.randomUUID(), id, reminderTime(command.startsAt()));
		repository.insertEvent(id, "CREATED", null, AppointmentStatus.PROGRAMADA, null, null, command.startsAt(),
				endsAt, null, actor.id());
		Appointment created = find(id);
		audit.record(AuditEventType.APPOINTMENT_CREATED, actor, created, Map.of("status", created.status().name()));
		events.publishEvent(new AppointmentMessageEvent(AppointmentMessageEvent.Kind.CREATED, id, created.patientId(),
				created.startsAt(), actor.id()));
		return views(List.of(created), true).get(0);
	}

	@Transactional
	public AppointmentView update(SonrisaUserDetails actor, UUID id, AppointmentCommand.Update command) {
		Appointment current = lock(id);
		if (!AppointmentStateMachine.editable(current.status())) {
			throw new ApiException(HttpStatus.CONFLICT, "La cita no se puede modificar en su estado actual.");
		}
		String reason = blankToNull(command.reason());
		if (command.serviceId() == null && reason == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el servicio o el motivo de la cita.");
		}
		if (command.serviceId() != null && !command.serviceId().equals(current.serviceId())) {
			catalog.requireActive(command.serviceId());
		}
		repository.updateDetails(id, command.serviceId(), reason, blankToNull(command.adminNotes()));
		repository.insertEvent(id, "UPDATED", current.status(), current.status(), null, null, null, null, null,
				actor.id());
		Appointment updated = find(id);
		audit.record(AuditEventType.APPOINTMENT_UPDATED, actor, updated, Map.of("status", updated.status().name()));
		return views(List.of(updated), true).get(0);
	}

	@Transactional
	public AppointmentView transition(SonrisaUserDetails actor, UUID id, AppointmentStatus to, String reason) {
		Appointment current = lock(id);
		if (!actor.permissions().contains(AppointmentStateMachine.requiredPermission(to))) {
			throw new ApiException(HttpStatus.FORBIDDEN, "No tiene permiso para realizar esta acción.");
		}
		String cleanReason = blankToNull(reason);
		if (to == AppointmentStatus.CANCELADA && (cleanReason == null || cleanReason.length() < 5
				|| cleanReason.length() > 300)) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"El motivo de la cancelación es obligatorio (entre 5 y 300 caracteres).");
		}
		if (!AppointmentStateMachine.canTransition(current.status(), to)) {
			throw new ApiException(HttpStatus.CONFLICT, TRANSITION_NOT_ALLOWED);
		}
		changeStatus(current, to, Instant.now(clock), cleanReason);
		if (to == AppointmentStatus.CANCELADA) {
			repository.cancelActiveReminder(id);
			events.publishEvent(new AppointmentMessageEvent(AppointmentMessageEvent.Kind.CANCELLED, id, current.patientId(),
					current.startsAt(), actor.id()));
		}
		repository.insertEvent(id, "STATUS_CHANGED", current.status(), to, null, null, null, null, cleanReason,
				actor.id());
		Appointment updated = find(id);
		audit.record(to == AppointmentStatus.CANCELADA ? AuditEventType.APPOINTMENT_CANCELLED
				: AuditEventType.APPOINTMENT_STATUS_CHANGED, actor, updated,
				Map.of("fromStatus", current.status().name(), "toStatus", to.name()));
		return views(List.of(updated), true).get(0);
	}

	/**
	 * Atomic reschedule: the old appointment becomes REPROGRAMADA, a new PROGRAMADA one is created and both get their
	 * history event and reminder bookkeeping. A clash with a third appointment (409) rolls everything back.
	 */
	@Transactional
	public AppointmentView reschedule(SonrisaUserDetails actor, UUID id, AppointmentCommand.Reschedule command) {
		Appointment old = lock(id);
		if (!AppointmentStateMachine.reschedulable(old.status())) {
			throw new ApiException(HttpStatus.CONFLICT, "La cita no se puede reprogramar en su estado actual.");
		}
		String reason = blankToNull(command.reason());
		if (reason == null || reason.length() < 5 || reason.length() > 300) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"El motivo de la reprogramación es obligatorio (entre 5 y 300 caracteres).");
		}
		requireNotPast(command.startsAt());
		int minutes = command.durationMinutes() != null ? validDuration(command.durationMinutes())
				: (int) old.durationMinutes();
		Instant endsAt = command.startsAt().plus(Duration.ofMinutes(minutes));
		// Free the old slot first so the new one may overlap it, then create the new appointment.
		changeStatus(old, AppointmentStatus.REPROGRAMADA, Instant.now(clock), null);
		repository.cancelActiveReminder(old.id());
		UUID newId = UUID.randomUUID();
		insertChecked(newId, old.patientId(), old.serviceId(), old.reason(), command.startsAt(), endsAt,
				old.adminNotes(), old.id(), actor.id());
		repository.linkRescheduledTo(old.id(), newId);
		repository.insertReminder(UUID.randomUUID(), newId, reminderTime(command.startsAt()));
		repository.insertEvent(old.id(), "RESCHEDULED", old.status(), AppointmentStatus.REPROGRAMADA, old.startsAt(),
				old.endsAt(), command.startsAt(), endsAt, reason, actor.id());
		repository.insertEvent(newId, "RESCHEDULE_CREATED", old.status(), AppointmentStatus.PROGRAMADA, old.startsAt(),
				old.endsAt(), command.startsAt(), endsAt, reason, actor.id());
		Appointment created = find(newId);
		Map<String, Object> extra = new LinkedHashMap<>();
		extra.put("fromAppointmentId", old.id().toString());
		extra.put("fromStatus", old.status().name());
		extra.put("toStatus", AppointmentStatus.PROGRAMADA.name());
		audit.record(AuditEventType.APPOINTMENT_RESCHEDULED, actor, created, extra);
		events.publishEvent(new AppointmentMessageEvent(AppointmentMessageEvent.Kind.SUPERSEDED, old.id(), old.patientId(),
				old.startsAt(), actor.id()));
		events.publishEvent(new AppointmentMessageEvent(AppointmentMessageEvent.Kind.RESCHEDULED, newId, created.patientId(),
				created.startsAt(), actor.id()));
		return views(List.of(created), true).get(0);
	}

	// ---- internals shared with the reminder service -----------------------------------------------

	Appointment lock(UUID id) {
		return repository.findForUpdate(id).orElseThrow(notFound());
	}

	Appointment find(UUID id) {
		return repository.find(id).orElseThrow(notFound());
	}

	/** Guarded status change: a concurrent change turns into a 409 instead of a lost update. */
	void changeStatus(Appointment current, AppointmentStatus to, Instant now, String reason) {
		if (repository.transition(current.id(), current.status(), to, now, reason) != 1) {
			throw new ApiException(HttpStatus.CONFLICT, TRANSITION_NOT_ALLOWED);
		}
	}

	List<AppointmentView> views(List<Appointment> appointments, boolean withEvents) {
		Set<UUID> appointmentIds = new LinkedHashSet<>();
		Set<UUID> patientIds = new LinkedHashSet<>();
		Set<UUID> serviceIds = new LinkedHashSet<>();
		for (Appointment a : appointments) {
			appointmentIds.add(a.id());
			patientIds.add(a.patientId());
			if (a.serviceId() != null) {
				serviceIds.add(a.serviceId());
			}
		}
		Map<UUID, PatientBrief> patientNames = patientIds.isEmpty() ? Map.of() : patients.briefs(patientIds);
		Map<UUID, ServiceSummary> serviceNames = serviceIds.isEmpty() ? Map.of() : catalog.summaries(serviceIds);
		Map<UUID, Reminder> reminders = repository.remindersOf(appointmentIds);
		Map<UUID, ConfirmationSummary> confirmationSummaries = confirmations.summaries(appointmentIds);
		return appointments.stream()
				.map(a -> new AppointmentView(a, patientNames.get(a.patientId()), a.serviceId() == null ? null : serviceNames.get(a.serviceId()),
						reminders.get(a.id()), confirmationSummaries.get(a.id()), withEvents ? repository.events(a.id()) : null))
				.toList();
	}

	private void requireNotPast(Instant startsAt) {
		if (startsAt.isBefore(Instant.now(clock).minus(PAST_TOLERANCE))) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "No se pueden agendar citas en una fecha u hora que ya pasó.");
		}
	}

	Instant reminderTime(Instant startsAt) {
		Instant due = startsAt.minus(Duration.ofHours(reminderLeadHours));
		Instant now = Instant.now(clock);
		return due.isAfter(now) ? due : now;
	}

	private void insertChecked(UUID id, UUID patientId, UUID serviceId, String reason, Instant startsAt,
			Instant endsAt, String adminNotes, UUID rescheduledFrom, UUID createdBy) {
		try {
			repository.insert(id, patientId, serviceId, reason, startsAt, endsAt, adminNotes, rescheduledFrom,
					createdBy);
		}
		catch (DataIntegrityViolationException ex) {
			if (isOverlap(ex)) {
				throw new ApiException(HttpStatus.CONFLICT, SLOT_TAKEN);
			}
			throw ex;
		}
		catch (ConcurrencyFailureException ex) {
			// Two overlapping inserts can wait on each other's exclusion check: PostgreSQL aborts one with a deadlock.
			throw new ApiException(HttpStatus.CONFLICT, SLOT_TAKEN);
		}
	}

	private static boolean isOverlap(Throwable ex) {
		for (Throwable t = ex; t != null; t = t.getCause()) {
			if (t instanceof SQLException sql && OVERLAP_SQLSTATE.equals(sql.getSQLState())) {
				return true;
			}
			if (t.getCause() == t) {
				break;
			}
		}
		return false;
	}

	private static int resolveDuration(Integer requested, ServiceSummary service) {
		if (requested != null) {
			return validDuration(requested);
		}
		if (service != null && service.suggestedDurationMinutes() != null) {
			return service.suggestedDurationMinutes();
		}
		throw new ApiException(HttpStatus.BAD_REQUEST,
				"Indique la duración de la cita: el servicio no tiene una duración sugerida.");
	}

	private static int validDuration(int minutes) {
		if (minutes < MIN_DURATION || minutes > MAX_DURATION) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"La duración debe estar entre " + MIN_DURATION + " y " + MAX_DURATION + " minutos.");
		}
		return minutes;
	}

	private static java.util.function.Supplier<ApiException> notFound() {
		return () -> new ApiException(HttpStatus.NOT_FOUND, "La cita no existe.");
	}

	static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
