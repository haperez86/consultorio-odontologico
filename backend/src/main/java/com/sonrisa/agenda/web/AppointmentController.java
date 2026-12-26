package com.sonrisa.agenda.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.agenda.application.AppointmentCommand;
import com.sonrisa.agenda.application.AppointmentOperationService;
import com.sonrisa.agenda.application.AppointmentService;
import com.sonrisa.agenda.application.AppointmentView;
import com.sonrisa.agenda.application.ReminderService;
import com.sonrisa.agenda.domain.AppointmentEvent;
import com.sonrisa.agenda.domain.AppointmentStatus;
import com.sonrisa.agenda.domain.ConfirmationSummary;
import com.sonrisa.agenda.domain.Reminder;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.PlainText;

/** Appointments (RF-011..RF-015, RF-018). Authorization by permission; the destination state decides it for transitions. */
@RestController
@RequestMapping("/api/appointments")
class AppointmentController {

	private final AppointmentService service;
	private final ReminderService reminders;
	private final AppointmentOperationService operations;

	AppointmentController(AppointmentService service, ReminderService reminders, AppointmentOperationService operations) {
		this.service = service;
		this.operations = operations;
		this.reminders = reminders;
	}

	record CreateRequest(
			@NotNull(message = "El paciente es obligatorio.") UUID patientId,
			UUID serviceId,
			@PlainText @Size(max = 200, message = "El motivo admite hasta 200 caracteres.") String reason,
			@NotNull(message = "La fecha y hora de inicio son obligatorias.") Instant startsAt,
			@Min(value = 5, message = "La duración debe estar entre 5 y 480 minutos.")
			@Max(value = 480, message = "La duración debe estar entre 5 y 480 minutos.") Integer durationMinutes,
			@PlainText(allowLineBreaks = true)
			@Size(max = 500, message = "Las notas administrativas admiten hasta 500 caracteres.") String adminNotes,
			/* Optional for earlier clients; with it, the operation must have been registered first. */
			UUID idempotencyKey) {

		AppointmentCommand.Create command() {
			return new AppointmentCommand.Create(patientId, serviceId, reason, startsAt, durationMinutes, adminNotes);
		}
	}

	record UpdateRequest(
			UUID serviceId,
			@PlainText @Size(max = 200, message = "El motivo admite hasta 200 caracteres.") String reason,
			@PlainText(allowLineBreaks = true)
			@Size(max = 500, message = "Las notas administrativas admiten hasta 500 caracteres.") String adminNotes) {
	}

	record TransitionRequest(
			@NotNull(message = "El estado de destino es obligatorio.") AppointmentStatus to,
			@PlainText @Size(max = 300, message = "El motivo admite hasta 300 caracteres.") String reason) {
	}

	record RescheduleRequest(
			@NotNull(message = "La nueva fecha y hora de inicio son obligatorias.") Instant startsAt,
			@Min(value = 5, message = "La duración debe estar entre 5 y 480 minutos.")
			@Max(value = 480, message = "La duración debe estar entre 5 y 480 minutos.") Integer durationMinutes,
			@PlainText @Size(max = 300, message = "El motivo admite hasta 300 caracteres.") String reason) {
	}

	record PatientRef(UUID id, String firstName, String lastName) {
	}

	record ServiceRef(UUID id, String name) {
	}

	record ReminderResponse(UUID id, String status, String blockedReason, Instant scheduledFor, Instant simulatedAt,
			String messagePreview) {

		static ReminderResponse of(Reminder r) {
			return r == null ? null : new ReminderResponse(r.id(), r.status(), r.blockedReason(), r.scheduledFor(),
					r.simulatedAt(), r.messagePreview());
		}
	}

	/** Answer of the patient and delivery of the request. Independent of the operational status of the appointment. */
	record ConfirmationResponse(UUID id, String status, String statusReason, Instant requestedAt, Instant expiresAt,
			Instant respondedAt, boolean overdue, int messageCount, String lastMessageStatus, String lastMessageBlockedReason,
			String lastMessageErrorCode, Instant lastMessageAt, Instant lastSentAt, Instant lastDeliveredAt, Instant lastReadAt) {

		static ConfirmationResponse of(ConfirmationSummary c) {
			return c == null ? null : new ConfirmationResponse(c.id(), c.status().name(), c.statusReason(), c.requestedAt(),
					c.expiresAt(), c.respondedAt(), c.overdue(), c.messageCount(), c.lastMessageStatus(),
					c.lastMessageBlockedReason(), c.lastMessageErrorCode(), c.lastMessageAt(), c.lastSentAt(),
					c.lastDeliveredAt(), c.lastReadAt());
		}
	}

	record AppointmentResponse(UUID id, PatientRef patient, ServiceRef service, String reason, Instant startsAt,
			Instant endsAt, long durationMinutes, AppointmentStatus status, String adminNotes, Instant checkedInAt,
			Instant startedAt, Instant completedAt, Instant cancelledAt, String cancellationReason,
			UUID rescheduledFromId, UUID rescheduledToId, ReminderResponse reminder, ConfirmationResponse confirmation,
			Instant createdAt,
			Instant updatedAt, List<EventResponse> events) {
	}

	record EventResponse(UUID id, String eventType, AppointmentStatus fromStatus, AppointmentStatus toStatus,
			Instant fromStartsAt, Instant fromEndsAt, Instant toStartsAt, Instant toEndsAt, String reason,
			String actorName, Instant occurredAt) {

		static EventResponse of(AppointmentEvent e) {
			return new EventResponse(e.id(), e.eventType(), e.fromStatus(), e.toStatus(), e.fromStartsAt(),
					e.fromEndsAt(), e.toStartsAt(), e.toEndsAt(), e.reason(), e.actorName(), e.occurredAt());
		}
	}

	static AppointmentResponse toResponse(AppointmentView v) {
		var a = v.appointment();
		List<EventResponse> events = v.detailed() ? v.events().stream().map(EventResponse::of).toList() : null;
		return new AppointmentResponse(a.id(),
				v.patient() == null ? new PatientRef(a.patientId(), null, null)
						: new PatientRef(v.patient().id(), v.patient().firstName(), v.patient().lastName()),
				v.service() == null ? null : new ServiceRef(v.service().id(), v.service().name()), a.reason(),
				a.startsAt(), a.endsAt(), a.durationMinutes(), a.status(), a.adminNotes(), a.checkedInAt(),
				a.startedAt(), a.completedAt(), a.cancelledAt(), a.cancellationReason(), a.rescheduledFromId(),
				a.rescheduledToId(), ReminderResponse.of(v.reminder()), ConfirmationResponse.of(v.confirmation()), a.createdAt(),
				a.updatedAt(), events);
	}

	@GetMapping
	@PreAuthorize("hasAuthority('appointment:read')")
	List<AppointmentResponse> list(@RequestParam Instant from, @RequestParam Instant to,
			@RequestParam(required = false) AppointmentStatus status,
			@RequestParam(required = false) UUID patientId) {
		return service.list(from, to, status, patientId).stream().map(AppointmentController::toResponse).toList();
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('appointment:read')")
	AppointmentResponse get(@PathVariable UUID id) {
		return toResponse(service.get(id));
	}

	@PostMapping
	@PreAuthorize("hasAuthority('appointment:write')")
	ResponseEntity<AppointmentResponse> create(@AuthenticationPrincipal SonrisaUserDetails actor,
			@Valid @RequestBody CreateRequest body) {
		if (body.idempotencyKey() == null) {
			return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(service.create(actor, body.command())));
		}
		AppointmentOperationService.Created result = AppointmentOperationController.auditing(operations, actor,
				body.idempotencyKey(), () -> operations.create(actor, body.idempotencyKey(), body.command()));
		return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
				.body(toResponse(result.appointment()));
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('appointment:write')")
	AppointmentResponse update(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody UpdateRequest body) {
		return toResponse(service.update(actor, id,
				new AppointmentCommand.Update(body.serviceId(), body.reason(), body.adminNotes())));
	}

	/** Either permission gets in; the service requires the one that matches the destination state. */
	@PostMapping("/{id}/transition")
	@PreAuthorize("hasAnyAuthority('appointment:write', 'appointment:attend')")
	AppointmentResponse transition(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody TransitionRequest body) {
		return toResponse(service.transition(actor, id, body.to(), body.reason()));
	}

	@PostMapping("/{id}/reschedule")
	@PreAuthorize("hasAuthority('appointment:write')")
	AppointmentResponse reschedule(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id,
			@Valid @RequestBody RescheduleRequest body) {
		return toResponse(service.reschedule(actor, id,
				new AppointmentCommand.Reschedule(body.startsAt(), body.durationMinutes(), body.reason())));
	}

	/** Simulation only: no message is ever sent. */
	@PostMapping("/{id}/reminder/simulate")
	@PreAuthorize("hasAuthority('appointment:write')")
	AppointmentResponse simulateReminder(@AuthenticationPrincipal SonrisaUserDetails actor, @PathVariable UUID id) {
		return toResponse(reminders.simulate(actor, id));
	}
}
